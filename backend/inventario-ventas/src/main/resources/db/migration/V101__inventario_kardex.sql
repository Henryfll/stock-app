-- Inventario: lotes, saldos, costo promedio, documentos y kárdex.
-- Documentos, líneas y movimientos son de solo inserción: un error se corrige con un movimiento nuevo (regla 1).

-- Plazo de aviso de caducidad (RF-30), configurable por negocio.
ALTER TABLE negocio_config ADD COLUMN dias_aviso_caducidad integer NOT NULL DEFAULT 30 CHECK (dias_aviso_caducidad BETWEEN 1 AND 365);

-- ---------- Lotes ----------

CREATE TABLE lote (
    negocio_id  bigint      NOT NULL CHECK (negocio_id > 0),
    id          bigint      GENERATED ALWAYS AS IDENTITY,
    producto_id bigint      NOT NULL,
    codigo      text        NOT NULL,
    -- el lote implícito "sin lote" de los productos que no controlan lotes
    implicito   boolean     NOT NULL DEFAULT false,
    caducidad   date,
    creado_en   timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    CHECK (NOT implicito OR caducidad IS NULL)
);
CREATE UNIQUE INDEX lote_codigo_unico ON lote (negocio_id, producto_id, codigo);
CREATE UNIQUE INDEX lote_implicito_unico ON lote (negocio_id, producto_id) WHERE implicito;

-- ---------- Saldos por local y lote ----------

CREATE TABLE saldo (
    negocio_id  bigint        NOT NULL CHECK (negocio_id > 0),
    id          bigint        GENERATED ALWAYS AS IDENTITY,
    local_id    bigint        NOT NULL,
    producto_id bigint        NOT NULL,
    lote_id     bigint        NOT NULL,
    cantidad    numeric(14, 2) NOT NULL CHECK (cantidad >= 0),
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, local_id) REFERENCES local (negocio_id, id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    FOREIGN KEY (negocio_id, lote_id) REFERENCES lote (negocio_id, id)
);
CREATE UNIQUE INDEX saldo_local_lote ON saldo (negocio_id, local_id, lote_id);
CREATE INDEX saldo_producto_local ON saldo (negocio_id, producto_id, local_id);

-- ---------- Costo promedio del producto, único para el negocio (regla 2) ----------

CREATE TABLE producto_costo (
    negocio_id      bigint        NOT NULL CHECK (negocio_id > 0),
    producto_id     bigint        NOT NULL,
    cantidad_total  numeric(14, 2) NOT NULL DEFAULT 0 CHECK (cantidad_total >= 0),
    -- nulo: "no disponible" (el producto nunca tuvo costo)
    costo_promedio  numeric(14, 2) CHECK (costo_promedio >= 0),
    valor_acumulado numeric(14, 2) NOT NULL DEFAULT 0,
    PRIMARY KEY (negocio_id, producto_id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id)
);

-- ---------- Documentos y kárdex ----------

CREATE TABLE documento (
    negocio_id       bigint      NOT NULL CHECK (negocio_id > 0),
    id               bigint      GENERATED ALWAYS AS IDENTITY,
    -- generado en el dispositivo; un reintento devuelve el documento original (RF-44)
    operacion_id     uuid        NOT NULL,
    tipo             text        NOT NULL CHECK (tipo IN ('ENTRADA', 'BAJA', 'TRANSFERENCIA', 'AJUSTE_CONTEO', 'AJUSTE_COSTO')),
    local_id         bigint      NOT NULL,
    local_destino_id bigint,
    motivo           text,
    proveedor        text,
    conteo_id        bigint,
    creado_por       bigint      NOT NULL,
    creado_en        timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, local_id) REFERENCES local (negocio_id, id),
    FOREIGN KEY (negocio_id, local_destino_id) REFERENCES local (negocio_id, id)
);
CREATE UNIQUE INDEX documento_operacion_unica ON documento (negocio_id, operacion_id);

CREATE TABLE documento_linea (
    negocio_id         bigint        NOT NULL CHECK (negocio_id > 0),
    id                 bigint        GENERATED ALWAYS AS IDENTITY,
    documento_id       bigint        NOT NULL,
    producto_id        bigint        NOT NULL,
    presentacion_id    bigint,
    cantidad_ingresada numeric(14, 2) NOT NULL CHECK (cantidad_ingresada > 0),
    cantidad_base      numeric(14, 2) NOT NULL CHECK (cantidad_base > 0),
    -- costo por unidad ingresada, tal como lo digitó el usuario
    costo_ingresado    numeric(14, 2) CHECK (costo_ingresado >= 0),
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, documento_id) REFERENCES documento (negocio_id, id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    FOREIGN KEY (negocio_id, presentacion_id) REFERENCES presentacion (negocio_id, id)
);

CREATE TABLE movimiento_kardex (
    negocio_id       bigint        NOT NULL CHECK (negocio_id > 0),
    id               bigint        GENERATED ALWAYS AS IDENTITY,
    documento_id     bigint        NOT NULL,
    linea_id         bigint,
    producto_id      bigint        NOT NULL,
    local_id         bigint        NOT NULL,
    lote_id          bigint        NOT NULL,
    tipo             text          NOT NULL CHECK (tipo IN ('ENTRADA', 'BAJA', 'TRANSFERENCIA_SALIDA', 'TRANSFERENCIA_ENTRADA',
                                                           'AJUSTE_CONTEO', 'AJUSTE_COSTO')),
    -- con signo: positiva suma al stock, negativa resta; cero solo en el ajuste de costo
    cantidad         numeric(14, 2) NOT NULL,
    -- valor total del movimiento; nulo cuando el producto aún no tiene costo
    valor            numeric(14, 2),
    -- entrada sin costo: valorada al promedio vigente hasta que se complete (regla 15)
    costo_pendiente  boolean       NOT NULL DEFAULT false,
    -- en la transferencia, la entrada apunta a su salida
    pareja_id        bigint,
    revierte_id      bigint,
    usuario_id       bigint        NOT NULL,
    motivo           text,
    fecha            timestamptz   NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, documento_id) REFERENCES documento (negocio_id, id),
    FOREIGN KEY (negocio_id, linea_id) REFERENCES documento_linea (negocio_id, id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    FOREIGN KEY (negocio_id, local_id) REFERENCES local (negocio_id, id),
    FOREIGN KEY (negocio_id, lote_id) REFERENCES lote (negocio_id, id),
    FOREIGN KEY (negocio_id, pareja_id) REFERENCES movimiento_kardex (negocio_id, id),
    FOREIGN KEY (negocio_id, revierte_id) REFERENCES movimiento_kardex (negocio_id, id),
    CHECK ((tipo = 'AJUSTE_COSTO') = (cantidad = 0)),
    CHECK (NOT costo_pendiente OR tipo = 'ENTRADA')
);
CREATE INDEX kardex_producto ON movimiento_kardex (negocio_id, producto_id, id DESC);
CREATE INDEX kardex_producto_local ON movimiento_kardex (negocio_id, producto_id, local_id, id DESC);
CREATE INDEX kardex_pendientes ON movimiento_kardex (negocio_id, id DESC) WHERE costo_pendiente;
CREATE INDEX kardex_fecha ON movimiento_kardex (negocio_id, producto_id, local_id, lote_id, fecha);

-- Una entrada sin costo se completa una sola vez; el movimiento original no se toca (regla 15).
CREATE TABLE costo_completado (
    negocio_id    bigint NOT NULL CHECK (negocio_id > 0),
    entrada_id    bigint NOT NULL,
    ajuste_id     bigint NOT NULL,
    PRIMARY KEY (negocio_id, entrada_id),
    FOREIGN KEY (negocio_id, entrada_id) REFERENCES movimiento_kardex (negocio_id, id),
    FOREIGN KEY (negocio_id, ajuste_id) REFERENCES movimiento_kardex (negocio_id, id)
);

-- Solo inserción, incluso para el dueño del esquema.
CREATE TRIGGER documento_solo_insercion BEFORE UPDATE OR DELETE ON documento FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER documento_no_se_trunca BEFORE TRUNCATE ON documento FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER linea_solo_insercion BEFORE UPDATE OR DELETE ON documento_linea FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER linea_no_se_trunca BEFORE TRUNCATE ON documento_linea FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER kardex_solo_insercion BEFORE UPDATE OR DELETE ON movimiento_kardex FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER kardex_no_se_trunca BEFORE TRUNCATE ON movimiento_kardex FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER costo_completado_solo_insercion BEFORE UPDATE OR DELETE ON costo_completado FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();

-- Y el rol de la aplicación ni siquiera tiene el permiso (cuando existe: en desarrollo local y en AWS).
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'inventario_app') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON documento, documento_linea, movimiento_kardex, costo_completado FROM inventario_app;
    END IF;
END $$;

-- ---------- Stock mínimo por local (BE-65) ----------

CREATE TABLE stock_minimo (
    negocio_id  bigint        NOT NULL CHECK (negocio_id > 0),
    producto_id bigint        NOT NULL,
    local_id    bigint        NOT NULL,
    minimo      numeric(14, 2) NOT NULL CHECK (minimo >= 0),
    PRIMARY KEY (negocio_id, producto_id, local_id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    FOREIGN KEY (negocio_id, local_id) REFERENCES local (negocio_id, id)
);

-- ---------- Conteos físicos (BE-66) ----------

CREATE TABLE conteo (
    negocio_id   bigint      NOT NULL CHECK (negocio_id > 0),
    id           bigint      GENERATED ALWAYS AS IDENTITY,
    local_id     bigint      NOT NULL,
    estado       text        NOT NULL DEFAULT 'ABIERTO' CHECK (estado IN ('ABIERTO', 'ENVIADO', 'APROBADO', 'CANCELADO')),
    -- hora de la base: lo contado se compara con el kárdex a esta hora
    hora_corte   timestamptz NOT NULL DEFAULT now(),
    nota         text,
    creado_por   bigint      NOT NULL,
    aprobado_por bigint,
    documento_id bigint,
    version_objeto bigint    NOT NULL DEFAULT 1,
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, local_id) REFERENCES local (negocio_id, id),
    FOREIGN KEY (negocio_id, documento_id) REFERENCES documento (negocio_id, id)
);
CREATE INDEX conteo_local ON conteo (negocio_id, local_id, id DESC);

CREATE TABLE conteo_linea (
    negocio_id  bigint        NOT NULL CHECK (negocio_id > 0),
    id          bigint        GENERATED ALWAYS AS IDENTITY,
    conteo_id   bigint        NOT NULL,
    producto_id bigint        NOT NULL,
    lote_id     bigint        NOT NULL,
    contado     numeric(14, 2) NOT NULL CHECK (contado >= 0),
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, conteo_id) REFERENCES conteo (negocio_id, id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    FOREIGN KEY (negocio_id, lote_id) REFERENCES lote (negocio_id, id)
);
CREATE UNIQUE INDEX conteo_linea_unica ON conteo_linea (negocio_id, conteo_id, producto_id, lote_id);

-- ---------- Revisión nocturna de saldos (BE-69) ----------

CREATE TABLE revision_saldos (
    id           bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    realizada_en timestamptz NOT NULL DEFAULT now(),
    negocios     integer     NOT NULL,
    diferencias  integer     NOT NULL,
    detalle      jsonb       NOT NULL
);
CREATE TRIGGER revision_solo_insercion BEFORE UPDATE OR DELETE ON revision_saldos FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
