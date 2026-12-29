-- Ventas, devoluciones, anulaciones y clientes (hito 7). Venta, líneas, devoluciones y anulaciones son de solo inserción,
-- como el kárdex: una venta anulada se muestra así porque existe su anulación, no porque se haya modificado.

-- Nuevos tipos de documento y de movimiento.
ALTER TABLE documento DROP CONSTRAINT documento_tipo_check;
ALTER TABLE documento ADD CONSTRAINT documento_tipo_check CHECK (tipo IN ('ENTRADA', 'BAJA', 'TRANSFERENCIA', 'AJUSTE_CONTEO', 'AJUSTE_COSTO',
        'VENTA', 'ANULACION_VENTA', 'DEVOLUCION_CLIENTE', 'DEVOLUCION_PROVEEDOR'));
ALTER TABLE movimiento_kardex DROP CONSTRAINT movimiento_kardex_tipo_check;
ALTER TABLE movimiento_kardex ADD CONSTRAINT movimiento_kardex_tipo_check CHECK (tipo IN ('ENTRADA', 'BAJA', 'TRANSFERENCIA_SALIDA',
        'TRANSFERENCIA_ENTRADA', 'AJUSTE_CONTEO', 'AJUSTE_COSTO', 'VENTA', 'ANULACION_VENTA', 'DEVOLUCION_CLIENTE', 'DEVOLUCION_PROVEEDOR'));

-- Copia de lectura de las formas de pago de la plataforma (la versión más alta gana).
CREATE TABLE forma_pago_ref (
    id             bigint  PRIMARY KEY,
    nombre         text    NOT NULL,
    activa         boolean NOT NULL,
    version_objeto bigint  NOT NULL
);

-- ---------- Clientes (BE-79) ----------

CREATE TABLE cliente (
    negocio_id     bigint      NOT NULL CHECK (negocio_id > 0),
    id             bigint      GENERATED ALWAYS AS IDENTITY,
    nombre         text        NOT NULL,
    tipo_identificacion text   CHECK (tipo_identificacion IN ('CEDULA', 'RUC', 'PASAPORTE')),
    identificacion text,
    correo         text,
    telefono       text,
    direccion      text,
    activo         boolean     NOT NULL DEFAULT true,
    version_objeto bigint      NOT NULL DEFAULT 1,
    creado_en      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id),
    CHECK ((tipo_identificacion IS NULL) = (identificacion IS NULL))
);
CREATE UNIQUE INDEX cliente_identificacion_unica ON cliente (negocio_id, lower(identificacion)) WHERE identificacion IS NOT NULL;
CREATE INDEX cliente_busqueda ON cliente USING gin (translate(lower(nombre), 'áéíóúüñ', 'aeiouun') public.gin_trgm_ops);

-- ---------- Ventas (BE-70..73) ----------

-- Número consecutivo por negocio, sin saltos: se toma al final de la transacción de la venta.
CREATE TABLE contador_negocio (
    negocio_id bigint PRIMARY KEY CHECK (negocio_id > 0),
    ultima_venta bigint NOT NULL DEFAULT 0
);

CREATE TABLE venta (
    negocio_id    bigint         NOT NULL CHECK (negocio_id > 0),
    id            bigint         GENERATED ALWAYS AS IDENTITY,
    documento_id  bigint         NOT NULL,
    numero        bigint         NOT NULL,
    local_id      bigint         NOT NULL,
    cliente_id    bigint,
    forma_pago_id bigint         NOT NULL,
    vendedor_id   bigint         NOT NULL,
    subtotal      numeric(14, 2) NOT NULL,   -- base imponible total (ya descontada)
    descuento     numeric(14, 2) NOT NULL,
    iva           numeric(14, 2) NOT NULL,
    total         numeric(14, 2) NOT NULL,
    fecha         timestamptz    NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id),
    UNIQUE (negocio_id, numero),
    UNIQUE (negocio_id, documento_id),
    FOREIGN KEY (negocio_id, documento_id) REFERENCES documento (negocio_id, id),
    FOREIGN KEY (negocio_id, local_id) REFERENCES local (negocio_id, id),
    FOREIGN KEY (negocio_id, cliente_id) REFERENCES cliente (negocio_id, id),
    CHECK (total = subtotal + iva)
);
CREATE INDEX venta_fecha ON venta (negocio_id, fecha DESC, id DESC);
CREATE INDEX venta_local_fecha ON venta (negocio_id, local_id, fecha DESC);
CREATE INDEX venta_cliente ON venta (negocio_id, cliente_id, id DESC) WHERE cliente_id IS NOT NULL;

CREATE TABLE venta_linea (
    negocio_id        bigint         NOT NULL CHECK (negocio_id > 0),
    id                bigint         GENERATED ALWAYS AS IDENTITY,
    venta_id          bigint         NOT NULL,
    linea_documento_id bigint        NOT NULL,                            -- la línea del documento cuyos movimientos descontaron el stock
    producto_id       bigint         NOT NULL,
    presentacion_id   bigint,
    cantidad          numeric(14, 2) NOT NULL CHECK (cantidad > 0),       -- en la unidad elegida
    cantidad_base     numeric(14, 2) NOT NULL CHECK (cantidad_base > 0),  -- lo que baja del stock
    precio_sin_iva    numeric(14, 2) NOT NULL,                            -- congelado, por unidad elegida
    descuento_tipo    text           CHECK (descuento_tipo IN ('PORCENTAJE', 'MONTO')),
    descuento_valor   numeric(14, 2),
    descuento         numeric(14, 2) NOT NULL DEFAULT 0,
    base              numeric(14, 2) NOT NULL,                            -- precio × cantidad − descuento
    tarifa_iva_id     bigint         NOT NULL,
    tarifa_porcentaje numeric(5, 2)  NOT NULL,                            -- la tarifa aplicada queda guardada
    iva               numeric(14, 2) NOT NULL,
    total             numeric(14, 2) NOT NULL,
    costo             numeric(14, 2),                                     -- congelado; nulo: no disponible (regla 15)
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, venta_id) REFERENCES venta (negocio_id, id),
    FOREIGN KEY (negocio_id, linea_documento_id) REFERENCES documento_linea (negocio_id, id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    CHECK (total = base + iva),
    CHECK (descuento >= 0 AND base >= 0)
);
CREATE INDEX venta_linea_venta ON venta_linea (negocio_id, venta_id);
CREATE INDEX venta_linea_producto ON venta_linea (negocio_id, producto_id);

CREATE TABLE venta_anulacion (
    negocio_id   bigint      NOT NULL CHECK (negocio_id > 0),
    venta_id     bigint      NOT NULL,
    documento_id bigint      NOT NULL,
    motivo       text        NOT NULL,
    usuario_id   bigint      NOT NULL,
    fecha        timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, venta_id),
    FOREIGN KEY (negocio_id, venta_id) REFERENCES venta (negocio_id, id),
    FOREIGN KEY (negocio_id, documento_id) REFERENCES documento (negocio_id, id)
);

-- ---------- Devoluciones (BE-74) ----------

CREATE TABLE devolucion (
    negocio_id     bigint      NOT NULL CHECK (negocio_id > 0),
    id             bigint      GENERATED ALWAYS AS IDENTITY,
    documento_id   bigint      NOT NULL,
    tipo           text        NOT NULL CHECK (tipo IN ('CLIENTE', 'PROVEEDOR')),
    venta_id       bigint,
    local_id       bigint      NOT NULL,
    regresa_stock  boolean,
    motivo         text,
    proveedor      text,
    usuario_id     bigint      NOT NULL,
    fecha          timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id),
    UNIQUE (negocio_id, documento_id),
    FOREIGN KEY (negocio_id, documento_id) REFERENCES documento (negocio_id, id),
    FOREIGN KEY (negocio_id, venta_id) REFERENCES venta (negocio_id, id),
    CHECK ((tipo = 'CLIENTE') = (venta_id IS NOT NULL)),
    CHECK ((tipo = 'CLIENTE') = (regresa_stock IS NOT NULL)),
    CHECK (regresa_stock IS DISTINCT FROM false OR motivo IS NOT NULL)
);
CREATE INDEX devolucion_venta ON devolucion (negocio_id, venta_id) WHERE venta_id IS NOT NULL;

CREATE TABLE devolucion_linea (
    negocio_id     bigint         NOT NULL CHECK (negocio_id > 0),
    id             bigint         GENERATED ALWAYS AS IDENTITY,
    devolucion_id  bigint         NOT NULL,
    venta_linea_id bigint,
    producto_id    bigint         NOT NULL,
    cantidad       numeric(14, 2) NOT NULL CHECK (cantidad > 0),       -- en la unidad de la línea vendida
    cantidad_base  numeric(14, 2) NOT NULL CHECK (cantidad_base > 0),
    base           numeric(14, 2),                                      -- dinero devuelto al cliente, sin IVA
    iva            numeric(14, 2),
    costo          numeric(14, 2),                                      -- costo congelado de lo devuelto (nulo si no hay)
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, devolucion_id) REFERENCES devolucion (negocio_id, id),
    FOREIGN KEY (negocio_id, venta_linea_id) REFERENCES venta_linea (negocio_id, id)
);
CREATE INDEX devolucion_linea_venta ON devolucion_linea (negocio_id, venta_linea_id);

CREATE TRIGGER venta_solo_insercion BEFORE UPDATE OR DELETE ON venta FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER venta_no_se_trunca BEFORE TRUNCATE ON venta FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER venta_linea_solo_insercion BEFORE UPDATE OR DELETE ON venta_linea FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER venta_linea_no_se_trunca BEFORE TRUNCATE ON venta_linea FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER anulacion_solo_insercion BEFORE UPDATE OR DELETE ON venta_anulacion FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER devolucion_solo_insercion BEFORE UPDATE OR DELETE ON devolucion FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER devolucion_linea_solo_insercion BEFORE UPDATE OR DELETE ON devolucion_linea FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'inventario_app') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON venta, venta_linea, venta_anulacion, devolucion, devolucion_linea FROM inventario_app;
    END IF;
END $$;
