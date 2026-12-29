-- Los catálogos sembrados en V101 nacieron sin evento: se publican ahora para que los demás servicios
-- (inventario-ventas guarda una copia local de las tarifas) los conozcan desde el primer arranque.
-- Cada consumidor se queda con la versión más alta, así que repetirlos no hace daño.

INSERT INTO evento_salida (id, tipo, version_esquema, negocio_id, version_objeto, ocurrido_en, datos)
SELECT gen_random_uuid(), 'TarifaIvaCambiada', 1, NULL, t.version_objeto, now(),
       jsonb_build_object('id', t.id, 'nombre', t.nombre, 'clase', t.clase, 'porcentaje', t.porcentaje,
                          'rigeDesde', t.rige_desde::text, 'activa', t.activa, 'reemplazadaPor', t.reemplazada_por)
FROM tarifa_iva t;

INSERT INTO evento_salida (id, tipo, version_esquema, negocio_id, version_objeto, ocurrido_en, datos)
SELECT gen_random_uuid(), 'FormaPagoCambiada', 1, NULL, f.version_objeto, now(),
       jsonb_build_object('id', f.id, 'nombre', f.nombre, 'activa', f.activa)
FROM forma_pago f;

INSERT INTO evento_salida (id, tipo, version_esquema, negocio_id, version_objeto, ocurrido_en, datos)
SELECT gen_random_uuid(), 'TipoNegocioCambiado', 1, NULL, t.version_objeto, now(),
       jsonb_build_object('id', t.id, 'nombre', t.nombre, 'controlaLotes', t.controla_lotes, 'activo', t.activo,
                          'categorias', coalesce((SELECT jsonb_agg(c.nombre ORDER BY c.nombre) FROM tipo_negocio_categoria c
                                                  WHERE c.tipo_negocio_id = t.id), '[]'::jsonb))
FROM tipo_negocio t;
