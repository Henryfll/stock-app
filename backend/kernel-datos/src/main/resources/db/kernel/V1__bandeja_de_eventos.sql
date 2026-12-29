-- Tablas comunes de cada servicio: bandeja de salida (outbox) y eventos ya procesados (consumidor idempotente).
-- Flyway las crea en el esquema del servicio. Las migraciones propias de cada servicio empiezan en V100.

CREATE TABLE evento_salida (
    id              uuid        PRIMARY KEY,
    tipo            text        NOT NULL,
    version_esquema integer     NOT NULL,
    negocio_id      bigint,
    version_objeto  bigint      NOT NULL,
    ocurrido_en     timestamptz NOT NULL,
    datos           jsonb       NOT NULL,
    creado_en       timestamptz NOT NULL DEFAULT now(),
    publicado_en    timestamptz,
    intentos        integer     NOT NULL DEFAULT 0,
    ultimo_error    text
);

CREATE INDEX evento_salida_pendientes ON evento_salida (creado_en) WHERE publicado_en IS NULL;

CREATE TABLE evento_procesado (
    consumidor   text        NOT NULL,
    evento_id    uuid        NOT NULL,
    procesado_en timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (consumidor, evento_id)
);
