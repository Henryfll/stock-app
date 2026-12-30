-- Descarga de datos del negocio (RF-45): una fila por solicitud; el archivo vive en el almacén de objetos, no aquí.
CREATE TABLE exportacion (
    negocio_id    bigint      NOT NULL REFERENCES negocio (id),
    id            bigint      GENERATED ALWAYS AS IDENTITY,
    solicitada_por bigint     NOT NULL,
    estado        text        NOT NULL CHECK (estado IN ('PENDIENTE', 'LISTA', 'FALLIDA', 'PURGADA')),
    clave_objeto  text,
    bytes         bigint,
    motivo_falla  text,
    solicitada_en timestamptz NOT NULL DEFAULT now(),
    lista_en      timestamptz,
    expira_en     timestamptz,
    PRIMARY KEY (negocio_id, id)
);
-- Una exportación en curso por negocio: pedir otra mientras tanto devuelve la misma.
CREATE UNIQUE INDEX exportacion_una_pendiente ON exportacion (negocio_id) WHERE estado = 'PENDIENTE';
CREATE INDEX exportacion_por_negocio ON exportacion (negocio_id, solicitada_en DESC);
