-- Esquema de auditoria-notificaciones: registros inalterables y cola de correos.

CREATE FUNCTION rechazar_cambio() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'La tabla % es de solo inserción', TG_TABLE_NAME;
END $$;

-- Registro de acciones del negocio (RF-43). El evento_id evita duplicados cuando el bus entrega dos veces.
CREATE TABLE registro_accion (
    negocio_id      bigint      NOT NULL CHECK (negocio_id > 0),
    id              bigint      GENERATED ALWAYS AS IDENTITY,
    evento_id       uuid        NOT NULL,
    actor_cuenta_id bigint,
    accion          text        NOT NULL,
    detalle         jsonb       NOT NULL DEFAULT '{}',
    ocurrido_en     timestamptz NOT NULL,
    registrado_en   timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id),
    UNIQUE (evento_id)
);
CREATE INDEX registro_accion_por_fecha ON registro_accion (negocio_id, ocurrido_en DESC, id DESC);
CREATE INDEX registro_accion_por_actor ON registro_accion (negocio_id, actor_cuenta_id, ocurrido_en DESC);

-- Registro del administrador (RF-59): nunca se muestra a los negocios.
CREATE TABLE registro_admin (
    id               bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    evento_id        uuid        NOT NULL UNIQUE,
    admin_cuenta_id  bigint,
    negocio_id       bigint,
    accion           text        NOT NULL,
    detalle          jsonb       NOT NULL DEFAULT '{}',
    ocurrido_en      timestamptz NOT NULL,
    registrado_en    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX registro_admin_por_fecha ON registro_admin (ocurrido_en DESC, id DESC);

CREATE TRIGGER registro_accion_inalterable BEFORE UPDATE OR DELETE ON registro_accion
    FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER registro_accion_sin_truncar BEFORE TRUNCATE ON registro_accion
    FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER registro_admin_inalterable BEFORE UPDATE OR DELETE ON registro_admin
    FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER registro_admin_sin_truncar BEFORE TRUNCATE ON registro_admin
    FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();

-- Cola de correos. Los datos (que pueden incluir un enlace con secreto) se borran al enviar o al agotar los intentos.
CREATE TABLE correo (
    id              bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    evento_id       uuid        NOT NULL UNIQUE,
    negocio_id      bigint,
    plantilla       text        NOT NULL,
    destinatario    text        NOT NULL,
    datos           jsonb,
    estado          text        NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE', 'ENVIADO', 'FALLIDO')),
    intentos        integer     NOT NULL DEFAULT 0,
    proximo_intento timestamptz NOT NULL DEFAULT now(),
    ultimo_error    text,
    creado_en       timestamptz NOT NULL DEFAULT now(),
    enviado_en      timestamptz
);
CREATE INDEX correo_pendientes ON correo (proximo_intento) WHERE estado = 'PENDIENTE';

-- Defensa en profundidad: el rol de aplicación solo puede insertar y leer los registros inalterables.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'auditoria_app') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON registro_accion, registro_admin FROM auditoria_app;
    END IF;
END $$;
