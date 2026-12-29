CREATE TABLE producto_prueba (
    negocio_id bigint NOT NULL,
    id         bigint GENERATED ALWAYS AS IDENTITY,
    nombre     text   NOT NULL,
    PRIMARY KEY (negocio_id, id),
    CHECK (negocio_id > 0)
);
