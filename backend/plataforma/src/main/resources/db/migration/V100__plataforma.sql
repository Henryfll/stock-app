-- Esquema de plataforma: negocios, alta (saga), catálogos globales y registro del administrador.

CREATE FUNCTION rechazar_cambio() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'La tabla % es de solo inserción', TG_TABLE_NAME USING ERRCODE = 'integrity_constraint_violation';
END $$;

CREATE TABLE tipo_negocio (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nombre         text    NOT NULL,
    controla_lotes boolean NOT NULL DEFAULT false,
    activo         boolean NOT NULL DEFAULT true,
    version_objeto bigint  NOT NULL DEFAULT 1
);
CREATE UNIQUE INDEX tipo_negocio_nombre_unico ON tipo_negocio (lower(nombre));

CREATE TABLE tipo_negocio_categoria (
    tipo_negocio_id bigint NOT NULL REFERENCES tipo_negocio (id),
    nombre          text   NOT NULL,
    PRIMARY KEY (tipo_negocio_id, nombre)
);

CREATE TABLE tarifa_iva (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nombre         text          NOT NULL,
    clase          text          NOT NULL CHECK (clase IN ('GRAVADA', 'CERO', 'EXENTO', 'NO_OBJETO')),
    porcentaje     numeric(5, 2) NOT NULL CHECK (porcentaje >= 0 AND porcentaje <= 100),
    rige_desde     date          NOT NULL,
    activa         boolean       NOT NULL DEFAULT true,
    reemplazada_por bigint       REFERENCES tarifa_iva (id),
    version_objeto bigint        NOT NULL DEFAULT 1,
    -- 0 % solo para las clases sin impuesto; las gravadas llevan porcentaje positivo
    CONSTRAINT tarifa_clase_porcentaje CHECK ((clase = 'GRAVADA' AND porcentaje > 0) OR (clase <> 'GRAVADA' AND porcentaje = 0)),
    CONSTRAINT tarifa_reemplazo CHECK (activa OR reemplazada_por IS NOT NULL)
);
CREATE UNIQUE INDEX tarifa_iva_nombre_unico ON tarifa_iva (lower(nombre));

CREATE TABLE forma_pago (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nombre         text    NOT NULL,
    activa         boolean NOT NULL DEFAULT true,
    version_objeto bigint  NOT NULL DEFAULT 1
);
CREATE UNIQUE INDEX forma_pago_nombre_unica ON forma_pago (lower(nombre));

CREATE TABLE parametro_plataforma (
    clave          text PRIMARY KEY,
    valor          text NOT NULL,
    version_objeto bigint NOT NULL DEFAULT 1
);

CREATE TABLE negocio (
    id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ruc                 text        NOT NULL,
    razon_social        text        NOT NULL,
    nombre_comercial    text        NOT NULL,
    tipo_contribuyente  text        NOT NULL CHECK (tipo_contribuyente IN ('PERSONA_NATURAL', 'SOCIEDAD')),
    regimen             text        NOT NULL CHECK (regimen IN ('GENERAL', 'RIMPE_EMPRENDEDOR', 'RIMPE_NEGOCIO_POPULAR')),
    tipo_negocio_id     bigint      NOT NULL REFERENCES tipo_negocio (id),
    estado              text        NOT NULL CHECK (estado IN ('ALTA_PENDIENTE', 'ACTIVO', 'SUSPENDIDO', 'DADO_DE_BAJA', 'ALTA_FALLIDA')),
    motivo_estado       text,
    dueno_correo        text        NOT NULL,
    dueno_nombre        text        NOT NULL,
    version_objeto      bigint      NOT NULL DEFAULT 1,
    creado_por          bigint      NOT NULL,
    creado_en           timestamptz NOT NULL DEFAULT now(),
    actualizado_en      timestamptz NOT NULL DEFAULT now()
);
-- Un RUC pertenece a un solo negocio que llegó a existir; el alta fallida nunca existió y libera el RUC (decisión de la sección 3.6).
CREATE UNIQUE INDEX negocio_ruc_unico ON negocio (ruc) WHERE estado <> 'ALTA_FALLIDA';
CREATE INDEX negocio_estado ON negocio (estado);

-- Avance de la saga del alta: un indicador por paso y el último error para que el administrador sepa qué reintentar.
CREATE TABLE alta_negocio (
    negocio_id          bigint      PRIMARY KEY REFERENCES negocio (id),
    alta_id             uuid        NOT NULL UNIQUE,
    paso_identidad      text        NOT NULL DEFAULT 'PENDIENTE' CHECK (paso_identidad IN ('PENDIENTE', 'HECHO')),
    paso_inventario     text        NOT NULL DEFAULT 'PENDIENTE' CHECK (paso_inventario IN ('PENDIENTE', 'HECHO', 'OMITIDO')),
    paso_activacion     text        NOT NULL DEFAULT 'PENDIENTE' CHECK (paso_activacion IN ('PENDIENTE', 'HECHO')),
    dueno_telefono      text,
    nombre_primer_local text        NOT NULL,
    ultimo_error        text,
    actualizado_en      timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE registro_admin_local (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    admin_cuenta_id bigint      NOT NULL,
    accion          text        NOT NULL,
    negocio_id      bigint,
    motivo          text,
    anterior        jsonb,
    nuevo           jsonb,
    ocurrido_en     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX registro_admin_local_fecha ON registro_admin_local (ocurrido_en DESC);
CREATE TRIGGER registro_admin_local_solo_insertar BEFORE UPDATE OR DELETE ON registro_admin_local
    FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER registro_admin_local_sin_truncar BEFORE TRUNCATE ON registro_admin_local
    FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();
