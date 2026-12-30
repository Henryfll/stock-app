-- Carga inicial por Excel (hito 8): registro de cada carga y control de "stock inicial una sola vez".

CREATE TABLE carga_excel (
    negocio_id    bigint      NOT NULL CHECK (negocio_id > 0),
    id            bigint      GENERATED ALWAYS AS IDENTITY,
    archivo       text        NOT NULL,
    huella        text        NOT NULL,                       -- SHA-256 del archivo
    estado        text        NOT NULL CHECK (estado IN ('VALIDADA', 'CON_ERRORES', 'CONFIRMADA')),
    filas         integer     NOT NULL,
    datos         jsonb       NOT NULL,                       -- las filas leídas, para confirmar sin volver a subir
    resultado     jsonb       NOT NULL,
    creado_por    bigint      NOT NULL,
    creado_en     timestamptz NOT NULL DEFAULT now(),
    confirmada_en timestamptz,
    PRIMARY KEY (negocio_id, id)
);
CREATE INDEX carga_excel_recientes ON carga_excel (negocio_id, id DESC);

-- Un mismo producto, local y lote recibe su stock inicial una sola vez; lo demás se corrige con un conteo (RF-20).
CREATE TABLE stock_inicial (
    negocio_id    bigint      NOT NULL CHECK (negocio_id > 0),
    producto_id   bigint      NOT NULL,
    local_id      bigint      NOT NULL,
    lote_id       bigint      NOT NULL,
    carga_id      bigint      NOT NULL,
    documento_id  bigint      NOT NULL,
    creado_en     timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, producto_id, local_id, lote_id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    FOREIGN KEY (negocio_id, local_id) REFERENCES local (negocio_id, id),
    FOREIGN KEY (negocio_id, lote_id) REFERENCES lote (negocio_id, id),
    FOREIGN KEY (negocio_id, carga_id) REFERENCES carga_excel (negocio_id, id),
    FOREIGN KEY (negocio_id, documento_id) REFERENCES documento (negocio_id, id)
);
CREATE TRIGGER stock_inicial_solo_insercion BEFORE UPDATE OR DELETE ON stock_inicial FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER stock_inicial_no_se_trunca BEFORE TRUNCATE ON stock_inicial FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'inventario_app') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON stock_inicial FROM inventario_app;
    END IF;
END $$;
