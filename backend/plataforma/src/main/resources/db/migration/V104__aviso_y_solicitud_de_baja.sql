-- BE-78 (RF-37): el dueño acepta el aviso «el registro no reemplaza la factura» al entrar por primera vez; queda quién y cuándo.
CREATE TABLE aceptacion_aviso (
    negocio_id    bigint      NOT NULL REFERENCES negocio (id),
    cuenta_id     bigint      NOT NULL,
    aviso         text        NOT NULL,
    version       integer     NOT NULL,
    aceptado_en   timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, cuenta_id, aviso, version)
);
CREATE OR REPLACE FUNCTION aceptacion_aviso_inmutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Las aceptaciones del aviso no se modifican ni se borran'; END $$;
CREATE TRIGGER aceptacion_aviso_solo_insercion BEFORE UPDATE OR DELETE ON aceptacion_aviso FOR EACH ROW EXECUTE FUNCTION aceptacion_aviso_inmutable();

-- BE-34 (RF-45, §9.3): el dueño solicita la baja del negocio; la ejecuta el administrador.
CREATE TABLE solicitud_baja (
    negocio_id     bigint      NOT NULL REFERENCES negocio (id),
    id             bigint      GENERATED ALWAYS AS IDENTITY,
    solicitada_por bigint      NOT NULL,
    motivo         text        NOT NULL,
    estado         text        NOT NULL CHECK (estado IN ('PENDIENTE', 'ATENDIDA', 'CANCELADA')),
    solicitada_en  timestamptz NOT NULL DEFAULT now(),
    resuelta_en    timestamptz,
    PRIMARY KEY (negocio_id, id)
);
CREATE UNIQUE INDEX solicitud_baja_una_pendiente ON solicitud_baja (negocio_id) WHERE estado = 'PENDIENTE';
