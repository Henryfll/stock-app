-- Esquema de identidad-acceso. Un único rol de aplicación con DML; los registros inalterables bloquean UPDATE/DELETE.

CREATE TABLE cuenta (
    id                      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tipo                    text        NOT NULL CHECK (tipo IN ('NEGOCIO', 'ADMINISTRADOR')),
    correo                  text        NOT NULL,
    nombre                  text        NOT NULL,
    telefono                text,
    hash_clave              text        NOT NULL,
    clave_temporal          boolean     NOT NULL DEFAULT false,
    clave_temporal_vence_en timestamptz,
    terminos_version        text,
    terminos_aceptados_en   timestamptz,
    activa                  boolean     NOT NULL DEFAULT true,
    intentos_fallidos       integer     NOT NULL DEFAULT 0,
    bloqueada_hasta         timestamptz,
    recorrido_visto         boolean     NOT NULL DEFAULT false,
    creada_en               timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX cuenta_correo_unico ON cuenta (lower(correo));

-- Copia local del estado del negocio, mantenida por eventos de plataforma (versión del objeto descarta desorden).
CREATE TABLE negocio_ref (
    negocio_id     bigint      PRIMARY KEY CHECK (negocio_id > 0),
    estado         text        NOT NULL,
    version_objeto bigint      NOT NULL,
    actualizado_en timestamptz NOT NULL DEFAULT now()
);

-- Copia local de locales, mantenida por eventos de inventario-ventas, para validar asignaciones.
CREATE TABLE local_ref (
    negocio_id     bigint  NOT NULL CHECK (negocio_id > 0),
    local_id       bigint  NOT NULL,
    activo         boolean NOT NULL,
    version_objeto bigint  NOT NULL,
    PRIMARY KEY (negocio_id, local_id)
);

CREATE TABLE rol (
    negocio_id bigint  NOT NULL CHECK (negocio_id > 0),
    id         bigint  GENERATED ALWAYS AS IDENTITY,
    nombre     text    NOT NULL,
    es_dueno   boolean NOT NULL DEFAULT false,
    activo     boolean NOT NULL DEFAULT true,
    PRIMARY KEY (negocio_id, id),
    UNIQUE (negocio_id, nombre)
);
-- Un solo rol Dueño por negocio.
CREATE UNIQUE INDEX rol_un_dueno_por_negocio ON rol (negocio_id) WHERE es_dueno;

CREATE TABLE rol_permiso (
    negocio_id bigint NOT NULL,
    rol_id     bigint NOT NULL,
    permiso    text   NOT NULL,
    PRIMARY KEY (negocio_id, rol_id, permiso),
    FOREIGN KEY (negocio_id, rol_id) REFERENCES rol (negocio_id, id) ON DELETE CASCADE
);

-- Una cuenta de negocio pertenece a un único negocio (el correo es único en la plataforma).
CREATE TABLE membresia (
    negocio_id bigint  NOT NULL CHECK (negocio_id > 0),
    id         bigint  GENERATED ALWAYS AS IDENTITY,
    cuenta_id  bigint  NOT NULL UNIQUE REFERENCES cuenta (id),
    rol_id     bigint  NOT NULL,
    activa     boolean NOT NULL DEFAULT true,
    PRIMARY KEY (negocio_id, id),
    UNIQUE (id),
    FOREIGN KEY (negocio_id, rol_id) REFERENCES rol (negocio_id, id)
);

CREATE TABLE membresia_local (
    negocio_id   bigint NOT NULL,
    membresia_id bigint NOT NULL,
    local_id     bigint NOT NULL,
    PRIMARY KEY (negocio_id, membresia_id, local_id),
    FOREIGN KEY (negocio_id, membresia_id) REFERENCES membresia (negocio_id, id) ON DELETE CASCADE
);

CREATE TABLE sesion (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    cuenta_id   bigint      NOT NULL REFERENCES cuenta (id),
    token_hash  text        NOT NULL UNIQUE,
    tipo        text        NOT NULL CHECK (tipo IN ('NEGOCIO', 'ADMINISTRADOR')),
    dispositivo text,
    ip          text,
    creada_en   timestamptz NOT NULL,
    ultimo_uso  timestamptz NOT NULL,
    revocada_en timestamptz
);
CREATE INDEX sesion_por_cuenta ON sesion (cuenta_id) WHERE revocada_en IS NULL;

CREATE TABLE token_recuperacion (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    cuenta_id  bigint      NOT NULL REFERENCES cuenta (id),
    token_hash text        NOT NULL UNIQUE,
    expira_en  timestamptz NOT NULL,
    usado_en   timestamptz
);

-- Registro de ingresos (RF-53): de solo inserción.
CREATE TABLE intento_ingreso (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    cuenta_id   bigint,
    negocio_id  bigint,
    correo      text        NOT NULL,
    ocurrido_en timestamptz NOT NULL,
    ip          text,
    dispositivo text,
    resultado   text        NOT NULL
);
CREATE INDEX intento_ingreso_por_negocio ON intento_ingreso (negocio_id, ocurrido_en DESC);

CREATE FUNCTION rechazar_cambio() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'La tabla % es de solo inserción', TG_TABLE_NAME;
END $$;

CREATE TRIGGER intento_ingreso_inalterable BEFORE UPDATE OR DELETE ON intento_ingreso
    FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER intento_ingreso_sin_truncar BEFORE TRUNCATE ON intento_ingreso
    FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();
