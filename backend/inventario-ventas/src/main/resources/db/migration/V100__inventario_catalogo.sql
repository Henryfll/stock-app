-- Catálogo de inventario-ventas: locales, categorías, unidades, productos, presentaciones y códigos de barras.
-- Todas las tablas de negocio llevan negocio_id (> 0) y las llaves foráneas son compuestas (negocio_id, id).

CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;

CREATE FUNCTION rechazar_cambio() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'La tabla % no admite este cambio', TG_TABLE_NAME USING ERRCODE = 'integrity_constraint_violation';
END $$;

-- ---------- Copias de lectura (se alimentan con eventos; la versión más alta gana) ----------

CREATE TABLE tarifa_iva_ref (
    id              bigint        PRIMARY KEY,
    nombre          text          NOT NULL,
    clase           text          NOT NULL,
    porcentaje      numeric(5, 2) NOT NULL,
    rige_desde      date          NOT NULL,
    activa          boolean       NOT NULL,
    reemplazada_por bigint,
    version_objeto  bigint        NOT NULL
);

-- Configuración propia del negocio, fijada en el alta.
CREATE TABLE negocio_config (
    negocio_id           bigint  PRIMARY KEY CHECK (negocio_id > 0),
    alta_id              uuid    NOT NULL UNIQUE,
    controla_lotes_inicial boolean NOT NULL DEFAULT false
);

-- ---------- Locales ----------

CREATE TABLE local (
    negocio_id     bigint      NOT NULL CHECK (negocio_id > 0),
    id             bigint      GENERATED ALWAYS AS IDENTITY,
    nombre         text        NOT NULL,
    direccion      text,
    telefono       text,
    codigo_sri     text,
    activo         boolean     NOT NULL DEFAULT true,
    version_objeto bigint      NOT NULL DEFAULT 1,
    creado_en      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id)
);
CREATE UNIQUE INDEX local_nombre_unico ON local (negocio_id, lower(nombre));

-- ---------- Categorías y unidades ----------

CREATE TABLE categoria (
    negocio_id bigint  NOT NULL CHECK (negocio_id > 0),
    id         bigint  GENERATED ALWAYS AS IDENTITY,
    nombre     text    NOT NULL,
    activa     boolean NOT NULL DEFAULT true,
    PRIMARY KEY (negocio_id, id)
);
CREATE UNIQUE INDEX categoria_nombre_unica ON categoria (negocio_id, lower(nombre));

CREATE TABLE unidad (
    negocio_id   bigint  NOT NULL CHECK (negocio_id > 0),
    id           bigint  GENERATED ALWAYS AS IDENTITY,
    nombre       text    NOT NULL,
    abreviatura  text    NOT NULL,
    es_comun     boolean NOT NULL DEFAULT false,
    activa       boolean NOT NULL DEFAULT true,
    PRIMARY KEY (negocio_id, id)
);
CREATE UNIQUE INDEX unidad_nombre_unica ON unidad (negocio_id, lower(nombre));
CREATE UNIQUE INDEX unidad_abreviatura_unica ON unidad (negocio_id, lower(abreviatura));

-- ---------- Productos ----------

CREATE TABLE producto (
    negocio_id      bigint        NOT NULL CHECK (negocio_id > 0),
    id              bigint        GENERATED ALWAYS AS IDENTITY,
    nombre          text          NOT NULL,
    precio_sin_iva  numeric(14, 2) NOT NULL CHECK (precio_sin_iva >= 0),
    tarifa_iva_id   bigint        NOT NULL REFERENCES tarifa_iva_ref (id),
    -- costo inicial y sugerido; el costo promedio sale siempre del kárdex (hito 6)
    costo           numeric(14, 2) CHECK (costo >= 0),
    categoria_id    bigint,
    unidad_id       bigint        NOT NULL,
    foto_clave      text,
    controla_lotes  boolean       NOT NULL DEFAULT false,
    stock_minimo    numeric(14, 2) CHECK (stock_minimo >= 0),
    eliminado       boolean       NOT NULL DEFAULT false,
    eliminado_en    timestamptz,
    version_objeto  bigint        NOT NULL DEFAULT 1,
    creado_en       timestamptz   NOT NULL DEFAULT now(),
    actualizado_en  timestamptz   NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, categoria_id) REFERENCES categoria (negocio_id, id),
    FOREIGN KEY (negocio_id, unidad_id) REFERENCES unidad (negocio_id, id),
    CHECK (eliminado = (eliminado_en IS NOT NULL))
);
CREATE INDEX producto_busqueda ON producto USING gin (translate(lower(nombre), 'áéíóúüñ', 'aeiouun') public.gin_trgm_ops) WHERE NOT eliminado;
CREATE INDEX producto_categoria ON producto (negocio_id, categoria_id) WHERE NOT eliminado;

CREATE TABLE presentacion (
    negocio_id     bigint        NOT NULL CHECK (negocio_id > 0),
    id             bigint        GENERATED ALWAYS AS IDENTITY,
    producto_id    bigint        NOT NULL,
    nombre         text          NOT NULL,
    -- cuántas unidades base contiene (1 quintal = 100 libras); el stock siempre se lleva en la unidad base
    equivalencia   numeric(14, 2) NOT NULL CHECK (equivalencia > 0),
    para_compra    boolean       NOT NULL DEFAULT true,
    para_venta     boolean       NOT NULL DEFAULT true,
    -- nulo: precio de la unidad base por la equivalencia
    precio_sin_iva numeric(14, 2) CHECK (precio_sin_iva >= 0),
    activa         boolean       NOT NULL DEFAULT true,
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    CHECK (para_compra OR para_venta)
);
CREATE UNIQUE INDEX presentacion_nombre_unica ON presentacion (negocio_id, producto_id, lower(nombre));

-- ---------- Códigos de barras (regla 25) ----------

CREATE TABLE codigo_barras (
    negocio_id      bigint  NOT NULL CHECK (negocio_id > 0),
    id              bigint  GENERATED ALWAYS AS IDENTITY,
    codigo          text    NOT NULL CHECK (codigo = btrim(codigo) AND length(codigo) BETWEEN 1 AND 64),
    producto_id     bigint  NOT NULL,
    presentacion_id bigint,
    principal       boolean NOT NULL DEFAULT false,
    creado_en       timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (negocio_id, id),
    FOREIGN KEY (negocio_id, producto_id) REFERENCES producto (negocio_id, id),
    FOREIGN KEY (negocio_id, presentacion_id) REFERENCES presentacion (negocio_id, id)
);
-- Único en el negocio, incluso frente a ítems eliminados o desactivados: la tabla nunca pierde filas.
CREATE UNIQUE INDEX codigo_barras_unico ON codigo_barras (negocio_id, codigo);
CREATE UNIQUE INDEX codigo_barras_un_principal ON codigo_barras (negocio_id, producto_id, coalesce(presentacion_id, 0)) WHERE principal;

CREATE FUNCTION codigo_inmutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.codigo <> OLD.codigo OR NEW.producto_id <> OLD.producto_id
            OR NEW.presentacion_id IS DISTINCT FROM OLD.presentacion_id OR NEW.negocio_id <> OLD.negocio_id THEN
        RAISE EXCEPTION 'Un código de barras no cambia de ítem ni se reutiliza' USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER codigo_barras_no_cambia BEFORE UPDATE ON codigo_barras FOR EACH ROW EXECUTE FUNCTION codigo_inmutable();
CREATE TRIGGER codigo_barras_no_se_borra BEFORE DELETE ON codigo_barras FOR EACH ROW EXECUTE FUNCTION rechazar_cambio();
CREATE TRIGGER codigo_barras_no_se_trunca BEFORE TRUNCATE ON codigo_barras FOR EACH STATEMENT EXECUTE FUNCTION rechazar_cambio();

-- Consecutivo del código interno P000123 por negocio.
CREATE TABLE secuencia_codigo (
    negocio_id bigint PRIMARY KEY CHECK (negocio_id > 0),
    ultimo     bigint NOT NULL DEFAULT 0
);
