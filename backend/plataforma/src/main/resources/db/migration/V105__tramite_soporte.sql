-- RF-60: cada trámite de soporte guarda quién verificó qué y cuándo, sin copia de documentos.
CREATE TABLE tramite_soporte (
    id              bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    negocio_id      bigint      NOT NULL REFERENCES negocio (id),
    tipo            text        NOT NULL CHECK (tipo IN ('CORRECCION_DATOS')),
    admin_cuenta_id bigint      NOT NULL,
    verificado      text        NOT NULL,
    resultado       jsonb       NOT NULL,
    creado_en       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX tramite_soporte_por_negocio ON tramite_soporte (negocio_id, creado_en DESC);
CREATE OR REPLACE FUNCTION tramite_soporte_inmutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Los trámites de soporte no se modifican ni se borran'; END $$;
CREATE TRIGGER tramite_soporte_solo_insercion BEFORE UPDATE OR DELETE ON tramite_soporte FOR EACH ROW EXECUTE FUNCTION tramite_soporte_inmutable();
