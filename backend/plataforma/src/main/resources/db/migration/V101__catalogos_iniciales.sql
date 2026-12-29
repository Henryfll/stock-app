-- Datos que la plataforma entrega precargados (AD-50, 52, 53, 54); el administrador los edita desde el panel.
INSERT INTO tarifa_iva (nombre, clase, porcentaje, rige_desde) VALUES
    ('IVA 15 %', 'GRAVADA', 15.00, DATE '2024-04-01'),
    ('IVA 5 %', 'GRAVADA', 5.00, DATE '2024-04-01'),
    ('IVA 0 %', 'CERO', 0.00, DATE '2000-01-01'),
    ('Exento de IVA', 'EXENTO', 0.00, DATE '2000-01-01'),
    ('No objeto de IVA', 'NO_OBJETO', 0.00, DATE '2000-01-01');

INSERT INTO forma_pago (nombre) VALUES ('Efectivo'), ('Transferencia'), ('Tarjeta');

INSERT INTO tipo_negocio (nombre, controla_lotes) VALUES
    ('Tienda de barrio', false),
    ('Alimentos y bebidas', true),
    ('Cosméticos y cuidado personal', true),
    ('Farmacia', true),
    ('Ferretería', false),
    ('Ropa y calzado', false),
    ('Otro', false);

INSERT INTO tipo_negocio_categoria (tipo_negocio_id, nombre)
SELECT t.id, c.nombre FROM tipo_negocio t JOIN (VALUES
    ('Tienda de barrio', 'Abarrotes'), ('Tienda de barrio', 'Bebidas'), ('Tienda de barrio', 'Lácteos'), ('Tienda de barrio', 'Limpieza'),
    ('Alimentos y bebidas', 'Lácteos'), ('Alimentos y bebidas', 'Embutidos'), ('Alimentos y bebidas', 'Bebidas'), ('Alimentos y bebidas', 'Snacks'),
    ('Cosméticos y cuidado personal', 'Cuidado de la piel'), ('Cosméticos y cuidado personal', 'Cabello'), ('Cosméticos y cuidado personal', 'Maquillaje'),
    ('Farmacia', 'Medicamentos'), ('Farmacia', 'Higiene'), ('Farmacia', 'Vitaminas'),
    ('Ferretería', 'Herramientas'), ('Ferretería', 'Eléctrico'), ('Ferretería', 'Plomería'),
    ('Ropa y calzado', 'Hombre'), ('Ropa y calzado', 'Mujer'), ('Ropa y calzado', 'Niños'),
    ('Otro', 'General')) AS c(tipo, nombre) ON c.tipo = t.nombre;

INSERT INTO parametro_plataforma (clave, valor) VALUES ('soporte.telefono', ''), ('soporte.whatsapp', '');
