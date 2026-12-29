package ec.stockapp.inventarioventas.producto;

import static ec.stockapp.inventarioventas.comun.Contexto.exigir;
import static ec.stockapp.inventarioventas.comun.Contexto.importe;
import static ec.stockapp.inventarioventas.comun.Contexto.opcional;
import static ec.stockapp.inventarioventas.comun.Contexto.texto;
import static ec.stockapp.inventarioventas.comun.Contexto.tiene;

import ec.stockapp.inventarioventas.comun.Pagina;
import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.inventarioventas.producto.Modelo.Codigo;
import ec.stockapp.inventarioventas.producto.Modelo.Datos;
import ec.stockapp.inventarioventas.producto.Modelo.DatosPresentacion;
import ec.stockapp.inventarioventas.producto.Modelo.ItemResuelto;
import ec.stockapp.inventarioventas.producto.Modelo.Presentacion;
import ec.stockapp.inventarioventas.producto.Modelo.Producto;
import ec.stockapp.inventarioventas.producto.Modelo.Tarifa;
import ec.stockapp.inventarioventas.stock.Existencias;
import ec.stockapp.kernel.dinero.Dinero;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Productos, presentaciones y códigos de barras (RF-14 a RF-19, RF-22, RF-23; BE-40 a BE-47). Todo el SQL lleva el
 * {@code negocio_id} de la petición; los permisos finos (precios, costos, lotes) se comprueban aquí porque dependen de
 * qué campo cambia, no solo de la ruta.
 */
@Service
public class ServicioProductos {

    private static final ZoneId ECUADOR = ZoneId.of("America/Guayaquil");

    private static final String SELECT = """
            SELECT p.id, p.nombre, p.precio_sin_iva, p.tarifa_iva_id, t.porcentaje, p.costo, p.categoria_id, c.nombre AS categoria,
                   p.unidad_id, u.abreviatura, p.foto_clave, p.controla_lotes, p.stock_minimo, p.version_objeto, cb.codigo AS codigo_principal
            FROM producto p
            JOIN tarifa_iva_ref t ON t.id = p.tarifa_iva_id
            JOIN unidad u ON u.negocio_id = p.negocio_id AND u.id = p.unidad_id
            LEFT JOIN categoria c ON c.negocio_id = p.negocio_id AND c.id = p.categoria_id
            LEFT JOIN codigo_barras cb ON cb.negocio_id = p.negocio_id AND cb.producto_id = p.id AND cb.presentacion_id IS NULL AND cb.principal
            """;

    private final JdbcClient jdbc;
    private final Emisor emisor;
    private final Existencias existencias;
    private final Clock reloj;

    public ServicioProductos(JdbcClient jdbc, Emisor emisor, Existencias existencias, Clock reloj) {
        this.jdbc = jdbc;
        this.emisor = emisor;
        this.existencias = existencias;
        this.reloj = reloj;
    }

    // ================= Precios =================

    /** Precio que paga el cliente: el precio sin IVA más el IVA de la tarifa, redondeado al centavo (regla 12). */
    public static BigDecimal precioFinal(BigDecimal sinIva, BigDecimal porcentaje) {
        Dinero base = Dinero.de(sinIva);
        return base.sumar(base.porcentaje(porcentaje)).valor();
    }

    private LocalDate hoy() {
        return reloj.instant().atZone(ECUADOR).toLocalDate();
    }

    @Transactional(readOnly = true)
    public List<Tarifa> tarifasVigentes() {
        return jdbc.sql("SELECT id, nombre, clase, porcentaje FROM tarifa_iva_ref WHERE activa AND rige_desde <= :hoy ORDER BY porcentaje DESC, nombre")
                .param("hoy", java.sql.Date.valueOf(hoy()))
                .query((rs, i) -> new Tarifa(rs.getLong("id"), rs.getString("nombre"), rs.getString("clase"), rs.getBigDecimal("porcentaje"))).list();
    }

    private BigDecimal porcentajeVigente(long tarifaId) {
        return jdbc.sql("SELECT porcentaje FROM tarifa_iva_ref WHERE id = :id AND activa AND rige_desde <= :hoy").param("id", tarifaId)
                .param("hoy", java.sql.Date.valueOf(hoy())).query(BigDecimal.class).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.VALIDACION, "La tarifa de IVA no existe o no está vigente."));
    }

    // ================= Lectura =================

    private Producto fila(ResultSet rs, boolean conCosto) throws SQLException {
        BigDecimal sinIva = rs.getBigDecimal("precio_sin_iva");
        BigDecimal pct = rs.getBigDecimal("porcentaje");
        return new Producto(rs.getLong("id"), rs.getString("nombre"), sinIva, rs.getLong("tarifa_iva_id"), pct, precioFinal(sinIva, pct),
                conCosto ? rs.getBigDecimal("costo") : null, (Long) rs.getObject("categoria_id"), rs.getString("categoria"), rs.getLong("unidad_id"),
                rs.getString("abreviatura"), rs.getString("foto_clave"), rs.getBoolean("controla_lotes"), rs.getBigDecimal("stock_minimo"),
                rs.getString("codigo_principal"), rs.getLong("version_objeto"), null, null);
    }

    @Transactional(readOnly = true)
    public Producto obtener(long negocioId, long id) {
        Producto p = jdbc.sql(SELECT + " WHERE p.negocio_id = :n AND p.id = :id AND NOT p.eliminado").param("n", negocioId).param("id", id)
                .query((rs, i) -> fila(rs, tiene(Permiso.VER_COSTOS_Y_UTILIDAD))).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        return conDetalle(negocioId, p);
    }

    private Producto conDetalle(long negocioId, Producto p) {
        return new Producto(p.id(), p.nombre(), p.precioSinIva(), p.tarifaIvaId(), p.tarifaIvaPorcentaje(), p.precioFinal(), p.costo(), p.categoriaId(),
                p.categoria(), p.unidadId(), p.unidad(), p.fotoClave(), p.controlaLotes(), p.stockMinimo(), p.codigoPrincipal(), p.version(),
                presentaciones(negocioId, p), codigos(negocioId, p.id()));
    }

    private List<Presentacion> presentaciones(long negocioId, Producto p) {
        return jdbc.sql("""
                SELECT pr.id, pr.nombre, pr.equivalencia, pr.para_compra, pr.para_venta, pr.precio_sin_iva, pr.activa, cb.codigo
                FROM presentacion pr
                LEFT JOIN codigo_barras cb ON cb.negocio_id = pr.negocio_id AND cb.presentacion_id = pr.id AND cb.principal
                WHERE pr.negocio_id = :n AND pr.producto_id = :p ORDER BY pr.equivalencia, lower(pr.nombre)
                """).param("n", negocioId).param("p", p.id()).query((rs, i) -> {
                    BigDecimal propio = rs.getBigDecimal("precio_sin_iva");
                    BigDecimal equivalencia = rs.getBigDecimal("equivalencia");
                    BigDecimal sinIva = propio != null ? propio : Dinero.de(p.precioSinIva()).por(ec.stockapp.kernel.dinero.Cantidad.de(equivalencia.toPlainString())).valor();
                    return new Presentacion(rs.getLong("id"), rs.getString("nombre"), equivalencia, rs.getBoolean("para_compra"), rs.getBoolean("para_venta"),
                            sinIva, propio != null, precioFinal(sinIva, p.tarifaIvaPorcentaje()), rs.getBoolean("activa"), rs.getString("codigo"));
                }).list();
    }

    private List<Codigo> codigos(long negocioId, long productoId) {
        return jdbc.sql("SELECT id, codigo, presentacion_id, principal FROM codigo_barras WHERE negocio_id = :n AND producto_id = :p ORDER BY id")
                .param("n", negocioId).param("p", productoId)
                .query((rs, i) -> new Codigo(rs.getLong("id"), rs.getString("codigo"), (Long) rs.getObject("presentacion_id"), rs.getBoolean("principal"))).list();
    }

    // ================= Búsqueda (RF-22) =================

    private static String normalizar(String texto) {
        return java.text.Normalizer.normalize(texto.toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /** Busca por nombre (sin distinguir mayúsculas ni tildes) o por código exacto; el ítem cuyo código coincide va primero. */
    @Transactional(readOnly = true)
    public Pagina<Producto> buscar(long negocioId, String q, Long categoriaId, int pagina, int tamano) {
        int tam = Math.max(1, Math.min(tamano, 200));
        int pag = Math.max(0, pagina);
        boolean conTexto = q != null && !q.isBlank();
        String exacto = conTexto ? q.trim() : null;
        String patron = conTexto ? "%" + normalizar(exacto).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" : null;
        String donde = " WHERE p.negocio_id = :n AND NOT p.eliminado"
                + (categoriaId != null ? " AND p.categoria_id = :cat" : "")
                + (conTexto ? """
                         AND (translate(lower(p.nombre), 'áéíóúüñ', 'aeiouun') LIKE :patron
                              OR EXISTS (SELECT 1 FROM codigo_barras x WHERE x.negocio_id = p.negocio_id AND x.producto_id = p.id AND x.codigo = :exacto))
                        """ : "");
        String orden = conTexto
                ? " ORDER BY (EXISTS (SELECT 1 FROM codigo_barras x WHERE x.negocio_id = p.negocio_id AND x.producto_id = p.id AND x.codigo = :exacto)) DESC, translate(lower(p.nombre), 'áéíóúüñ', 'aeiouun'), p.id"
                : " ORDER BY translate(lower(p.nombre), 'áéíóúüñ', 'aeiouun'), p.id";
        boolean costo = tiene(Permiso.VER_COSTOS_Y_UTILIDAD);
        var consulta = jdbc.sql(SELECT + donde + orden + " LIMIT :lim OFFSET :off").param("n", negocioId).param("lim", tam).param("off", (long) pag * tam);
        var conteo = jdbc.sql("SELECT count(*) FROM producto p" + donde).param("n", negocioId);
        if (categoriaId != null) {
            consulta = consulta.param("cat", categoriaId);
            conteo = conteo.param("cat", categoriaId);
        }
        if (conTexto) {
            consulta = consulta.param("patron", patron).param("exacto", exacto);
            conteo = conteo.param("patron", patron).param("exacto", exacto);
        }
        List<Producto> items = consulta.query((rs, i) -> fila(rs, costo)).list();
        return new Pagina<>(items, conteo.query(Long.class).single(), pag, tam);
    }

    /** Resuelve un código escaneado al producto o presentación que identifica y a cuántas unidades base equivale (BE-45). */
    @Transactional(readOnly = true)
    public ItemResuelto resolverCodigo(long negocioId, String codigo) {
        String c = codigo == null ? "" : codigo.trim();
        var fila = jdbc.sql("""
                SELECT cb.codigo, cb.presentacion_id, pr.nombre AS presentacion, pr.equivalencia, pr.precio_sin_iva AS precio_presentacion, pr.activa AS presentacion_activa,
                       p.id, p.nombre, p.precio_sin_iva, p.controla_lotes, p.costo, t.porcentaje, u.abreviatura
                FROM codigo_barras cb
                JOIN producto p ON p.negocio_id = cb.negocio_id AND p.id = cb.producto_id
                JOIN tarifa_iva_ref t ON t.id = p.tarifa_iva_id
                JOIN unidad u ON u.negocio_id = p.negocio_id AND u.id = p.unidad_id
                LEFT JOIN presentacion pr ON pr.negocio_id = cb.negocio_id AND pr.id = cb.presentacion_id
                WHERE cb.negocio_id = :n AND cb.codigo = :c AND NOT p.eliminado
                """).param("n", negocioId).param("c", c).query((rs, i) -> {
                    boolean esPresentacion = rs.getObject("presentacion_id") != null;
                    if (esPresentacion && !rs.getBoolean("presentacion_activa")) {
                        return null;
                    }
                    BigDecimal pct = rs.getBigDecimal("porcentaje");
                    BigDecimal base = rs.getBigDecimal("precio_sin_iva");
                    BigDecimal equivalencia = esPresentacion ? rs.getBigDecimal("equivalencia") : BigDecimal.ONE;
                    BigDecimal propio = rs.getBigDecimal("precio_presentacion");
                    BigDecimal sinIva = !esPresentacion ? base : propio != null ? propio
                            : Dinero.de(base).por(ec.stockapp.kernel.dinero.Cantidad.de(equivalencia.toPlainString())).valor();
                    return new ItemResuelto(rs.getString("codigo"), rs.getLong("id"), (Long) rs.getObject("presentacion_id"), rs.getString("nombre"),
                            rs.getString("presentacion"), equivalencia, rs.getString("abreviatura"), sinIva, pct, precioFinal(sinIva, pct),
                            rs.getBoolean("controla_lotes"), tiene(Permiso.VER_COSTOS_Y_UTILIDAD) ? rs.getBigDecimal("costo") : null);
                }).list().stream().filter(java.util.Objects::nonNull).findFirst();
        return fila.orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "Código no encontrado."));
    }

    // ================= Crear, editar, eliminar, duplicar =================

    @Transactional
    public Producto crear(long negocioId, long actor, Datos d) {
        String nombre = texto(d.nombre(), "El nombre", 160);
        if (d.precioSinIva() == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El precio sin IVA es obligatorio.");
        }
        BigDecimal precio = importe(d.precioSinIva());
        if (precio.signum() < 0) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El precio no puede ser negativo.");
        }
        if (d.tarifaIvaId() == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La tarifa de IVA es obligatoria.");
        }
        porcentajeVigente(d.tarifaIvaId());
        BigDecimal costo = costoPermitido(d.costo());
        BigDecimal minimo = null;
        boolean lotes = lotesPorDefecto(negocioId);
        if (d.controlaLotes() != null || d.stockMinimo() != null) {
            exigir(Permiso.DEFINIR_STOCK_MINIMO_Y_LOTES);
            lotes = d.controlaLotes() != null ? d.controlaLotes() : lotes;
            minimo = d.stockMinimo() == null ? null : importe(d.stockMinimo());
        }
        long unidad = d.unidadId() != null ? unidadActiva(negocioId, d.unidadId()) : unidadBase(negocioId);
        if (d.categoriaId() != null) {
            categoriaActiva(negocioId, d.categoriaId());
        }
        long id = jdbc.sql("""
                INSERT INTO producto (negocio_id, nombre, precio_sin_iva, tarifa_iva_id, costo, categoria_id, unidad_id, foto_clave, controla_lotes, stock_minimo)
                VALUES (:n, :nombre, :precio, :tarifa, :costo, :cat, :unidad, :foto, :lotes, :minimo) RETURNING id
                """).param("n", negocioId).param("nombre", nombre).param("precio", precio).param("tarifa", d.tarifaIvaId()).param("costo", costo)
                .param("cat", d.categoriaId()).param("unidad", unidad).param("foto", opcional(d.fotoClave(), "La foto", 200)).param("lotes", lotes)
                .param("minimo", minimo).query(Long.class).single();
        asignarCodigos(negocioId, id, null, d.codigo(), d.codigosAdicionales());
        emisor.accion(negocioId, actor, "PRODUCTO_CREADO", Map.of("productoId", id, "nombre", nombre));
        return obtener(negocioId, id);
    }

    @Transactional
    public Producto editar(long negocioId, long actor, long id, Datos d) {
        var actual = bloquear(negocioId, id);
        if (d.version() != null && d.version() != actual.version()) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Alguien más cambió este producto. Recarga para ver los cambios.");
        }
        String nombre = texto(d.nombre(), "El nombre", 160);
        BigDecimal precio = d.precioSinIva() == null ? actual.precio() : importe(d.precioSinIva());
        if (precio.signum() < 0) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El precio no puede ser negativo.");
        }
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("productoId", id);
        if (precio.compareTo(actual.precio()) != 0) {
            exigir(Permiso.CAMBIAR_PRECIOS);
            detalle.put("precioAnterior", actual.precio());
            detalle.put("precioNuevo", precio);
        }
        long tarifa = d.tarifaIvaId() == null ? actual.tarifaId() : d.tarifaIvaId();
        if (tarifa != actual.tarifaId()) {
            exigir(Permiso.CAMBIAR_PRECIOS);
            porcentajeVigente(tarifa);
            detalle.put("tarifaAnterior", actual.tarifaId());
            detalle.put("tarifaNueva", tarifa);
        }
        BigDecimal costo = actual.costo();
        if (d.costo() != null && (costo == null || importe(d.costo()).compareTo(costo) != 0)) {
            costo = costoPermitido(d.costo());
            detalle.put("costoCambiado", true);
        }
        boolean lotes = d.controlaLotes() == null ? actual.lotes() : d.controlaLotes();
        BigDecimal minimo = d.stockMinimo() == null ? actual.minimo() : importe(d.stockMinimo());
        if (lotes != actual.lotes() || (minimo == null ? actual.minimo() != null : actual.minimo() == null || minimo.compareTo(actual.minimo()) != 0)) {
            exigir(Permiso.DEFINIR_STOCK_MINIMO_Y_LOTES);
        }
        Long categoria = d.categoriaId();
        if (categoria != null && !categoria.equals(actual.categoriaId())) {
            categoriaActiva(negocioId, categoria);
        }
        long unidad = d.unidadId() == null ? actual.unidadId() : d.unidadId();
        if (unidad != actual.unidadId()) {
            unidadActiva(negocioId, unidad);
        }
        jdbc.sql("""
                UPDATE producto SET nombre = :nombre, precio_sin_iva = :precio, tarifa_iva_id = :tarifa, costo = :costo, categoria_id = :cat,
                       unidad_id = :unidad, foto_clave = :foto, controla_lotes = :lotes, stock_minimo = :minimo,
                       version_objeto = version_objeto + 1, actualizado_en = :ahora
                WHERE negocio_id = :n AND id = :id
                """).param("nombre", nombre).param("precio", precio).param("tarifa", tarifa).param("costo", costo).param("cat", categoria)
                .param("unidad", unidad).param("foto", opcional(d.fotoClave(), "La foto", 200)).param("lotes", lotes).param("minimo", minimo)
                .param("ahora", Timestamp.from(reloj.instant())).param("n", negocioId).param("id", id).update();
        emisor.accion(negocioId, actor, "PRODUCTO_EDITADO", detalle);
        return obtener(negocioId, id);
    }

    @Transactional
    public void eliminar(long negocioId, long actor, long id) {
        bloquear(negocioId, id);
        if (existencias.hayDeProducto(negocioId, id)) {
            throw new ErrorNegocio(CodigoError.CONFLICTO,
                    "El producto aún tiene stock. Déjalo en cero con una baja, una transferencia o un conteo antes de eliminarlo.");
        }
        jdbc.sql("UPDATE producto SET eliminado = true, eliminado_en = :ahora, version_objeto = version_objeto + 1 WHERE negocio_id = :n AND id = :id")
                .param("ahora", Timestamp.from(reloj.instant())).param("n", negocioId).param("id", id).update();
        emisor.accion(negocioId, actor, "PRODUCTO_ELIMINADO", Map.of("productoId", id));
    }

    /** Copia nombre, categoría, unidad, IVA, precio, foto, lotes y presentaciones; no copia stock, kárdex, costo ni códigos (RF-19). */
    @Transactional
    public Producto duplicar(long negocioId, long actor, long origenId, String nombreNuevo) {
        var o = bloquear(negocioId, origenId);
        String nombre = texto(nombreNuevo, "El nombre", 160);
        long id = jdbc.sql("""
                INSERT INTO producto (negocio_id, nombre, precio_sin_iva, tarifa_iva_id, categoria_id, unidad_id, foto_clave, controla_lotes)
                SELECT negocio_id, :nombre, precio_sin_iva, tarifa_iva_id, categoria_id, unidad_id, foto_clave, controla_lotes
                FROM producto WHERE negocio_id = :n AND id = :o RETURNING id
                """).param("nombre", nombre).param("n", negocioId).param("o", origenId).query(Long.class).single();
        asignarCodigos(negocioId, id, null, null, null);
        var presentaciones = jdbc.sql("SELECT id FROM presentacion WHERE negocio_id = :n AND producto_id = :o AND activa ORDER BY id")
                .param("n", negocioId).param("o", origenId).query(Long.class).list();
        for (long pr : presentaciones) {
            long copia = jdbc.sql("""
                    INSERT INTO presentacion (negocio_id, producto_id, nombre, equivalencia, para_compra, para_venta, precio_sin_iva)
                    SELECT negocio_id, :nuevo, nombre, equivalencia, para_compra, para_venta, precio_sin_iva FROM presentacion
                    WHERE negocio_id = :n AND id = :pr RETURNING id
                    """).param("nuevo", id).param("n", negocioId).param("pr", pr).query(Long.class).single();
            asignarCodigos(negocioId, id, copia, null, null);
        }
        emisor.accion(negocioId, actor, "PRODUCTO_DUPLICADO", Map.of("productoId", id, "origenId", o.id()));
        return obtener(negocioId, id);
    }

    // ================= Presentaciones (RF-17) =================

    @Transactional
    public Producto agregarPresentacion(long negocioId, long actor, long productoId, DatosPresentacion d) {
        bloquear(negocioId, productoId);
        String nombre = texto(d.nombre(), "El nombre", 60);
        BigDecimal equivalencia = equivalencia(d.equivalencia());
        boolean compra = d.paraCompra() == null || d.paraCompra();
        boolean venta = d.paraVenta() == null || d.paraVenta();
        BigDecimal precio = precioPropio(d.precioSinIva());
        long id;
        try {
            id = jdbc.sql("""
                    INSERT INTO presentacion (negocio_id, producto_id, nombre, equivalencia, para_compra, para_venta, precio_sin_iva)
                    VALUES (:n, :p, :nombre, :eq, :compra, :venta, :precio) RETURNING id
                    """).param("n", negocioId).param("p", productoId).param("nombre", nombre).param("eq", equivalencia).param("compra", compra)
                    .param("venta", venta).param("precio", precio).query(Long.class).single();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Este producto ya tiene una presentación con ese nombre.");
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La presentación debe servir para comprar o para vender.");
        }
        asignarCodigos(negocioId, productoId, id, d.codigo(), null);
        emisor.accion(negocioId, actor, "PRESENTACION_CREADA", Map.of("productoId", productoId, "presentacionId", id, "equivalencia", equivalencia));
        return obtener(negocioId, productoId);
    }

    @Transactional
    public Producto editarPresentacion(long negocioId, long actor, long presentacionId, DatosPresentacion d) {
        var fila = jdbc.sql("SELECT producto_id, equivalencia, precio_sin_iva FROM presentacion WHERE negocio_id = :n AND id = :id FOR UPDATE")
                .param("n", negocioId).param("id", presentacionId).query((rs, i) -> new Object[] {rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3)})
                .optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        long productoId = (Long) fila[0];
        bloquear(negocioId, productoId);
        BigDecimal equivalencia = d.equivalencia() == null ? (BigDecimal) fila[1] : equivalencia(d.equivalencia());
        BigDecimal anterior = (BigDecimal) fila[2];
        BigDecimal precio = d.precioSinIva() == null ? anterior : precioPropio(d.precioSinIva());
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("productoId", productoId);
        detalle.put("presentacionId", presentacionId);
        if (equivalencia.compareTo((BigDecimal) fila[1]) != 0) {
            detalle.put("equivalenciaAnterior", fila[1]);
            detalle.put("equivalenciaNueva", equivalencia);
        }
        if (precio != null && (anterior == null || precio.compareTo(anterior) != 0)) {
            detalle.put("precioAnterior", anterior);
            detalle.put("precioNuevo", precio);
        }
        try {
            jdbc.sql("""
                    UPDATE presentacion SET nombre = :nombre, equivalencia = :eq, para_compra = coalesce(:compra, para_compra),
                           para_venta = coalesce(:venta, para_venta), precio_sin_iva = :precio
                    WHERE negocio_id = :n AND id = :id
                    """).param("nombre", texto(d.nombre(), "El nombre", 60)).param("eq", equivalencia).param("compra", d.paraCompra())
                    .param("venta", d.paraVenta()).param("precio", precio).param("n", negocioId).param("id", presentacionId).update();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Este producto ya tiene una presentación con ese nombre.");
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La presentación debe servir para comprar o para vender.");
        }
        emisor.accion(negocioId, actor, "PRESENTACION_EDITADA", detalle);
        return obtener(negocioId, productoId);
    }

    @Transactional
    public Producto activarPresentacion(long negocioId, long actor, long presentacionId, boolean activa) {
        long productoId = jdbc.sql("SELECT producto_id FROM presentacion WHERE negocio_id = :n AND id = :id FOR UPDATE").param("n", negocioId)
                .param("id", presentacionId).query(Long.class).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        jdbc.sql("UPDATE presentacion SET activa = :a WHERE negocio_id = :n AND id = :id").param("a", activa).param("n", negocioId).param("id", presentacionId).update();
        emisor.accion(negocioId, actor, activa ? "PRESENTACION_ACTIVADA" : "PRESENTACION_DESACTIVADA", Map.of("productoId", productoId, "presentacionId", presentacionId));
        return obtener(negocioId, productoId);
    }

    private static BigDecimal equivalencia(BigDecimal valor) {
        if (valor == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La equivalencia es obligatoria.");
        }
        BigDecimal e = importe(valor);
        if (e.signum() <= 0) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "La equivalencia debe ser mayor que cero.");
        }
        return e;
    }

    /** Un precio propio de la presentación solo lo fija quien puede cambiar precios. */
    private static BigDecimal precioPropio(BigDecimal valor) {
        if (valor == null) {
            return null;
        }
        exigir(Permiso.CAMBIAR_PRECIOS);
        BigDecimal p = importe(valor);
        if (p.signum() < 0) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El precio no puede ser negativo.");
        }
        return p;
    }

    // ================= Códigos de barras (RF-18, regla 25) =================

    @Transactional
    public Producto agregarCodigo(long negocioId, long actor, long productoId, Long presentacionId, String codigo, boolean principal) {
        bloquear(negocioId, productoId);
        if (presentacionId != null) {
            jdbc.sql("SELECT 1 FROM presentacion WHERE negocio_id = :n AND id = :pr AND producto_id = :p").param("n", negocioId).param("pr", presentacionId)
                    .param("p", productoId).query(Integer.class).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        }
        String c = normalizarCodigo(codigo);
        if (principal) {
            jdbc.sql("UPDATE codigo_barras SET principal = false WHERE negocio_id = :n AND producto_id = :p AND coalesce(presentacion_id, 0) = coalesce(:pr, 0) AND principal")
                    .param("n", negocioId).param("p", productoId).param("pr", presentacionId).update();
        }
        boolean hay = hayPrincipal(negocioId, productoId, presentacionId);
        insertarCodigo(negocioId, productoId, presentacionId, c, principal || !hay);
        emisor.accion(negocioId, actor, "CODIGO_ASIGNADO", Map.of("productoId", productoId, "codigo", c));
        return obtener(negocioId, productoId);
    }

    @Transactional
    public Producto hacerPrincipal(long negocioId, long actor, long codigoId) {
        var fila = jdbc.sql("SELECT producto_id, presentacion_id FROM codigo_barras WHERE negocio_id = :n AND id = :id").param("n", negocioId).param("id", codigoId)
                .query((rs, i) -> new Object[] {rs.getLong(1), rs.getObject(2)}).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        long productoId = (Long) fila[0];
        Long presentacionId = (Long) fila[1];
        bloquear(negocioId, productoId);
        jdbc.sql("UPDATE codigo_barras SET principal = false WHERE negocio_id = :n AND producto_id = :p AND coalesce(presentacion_id, 0) = coalesce(:pr, 0) AND principal")
                .param("n", negocioId).param("p", productoId).param("pr", presentacionId).update();
        jdbc.sql("UPDATE codigo_barras SET principal = true WHERE negocio_id = :n AND id = :id").param("n", negocioId).param("id", codigoId).update();
        emisor.accion(negocioId, actor, "CODIGO_PRINCIPAL_CAMBIADO", Map.of("productoId", productoId, "codigoId", codigoId));
        return obtener(negocioId, productoId);
    }

    private boolean hayPrincipal(long negocioId, long productoId, Long presentacionId) {
        return jdbc.sql("SELECT count(*) FROM codigo_barras WHERE negocio_id = :n AND producto_id = :p AND coalesce(presentacion_id, 0) = coalesce(:pr, 0) AND principal")
                .param("n", negocioId).param("p", productoId).param("pr", presentacionId).query(Long.class).single() > 0;
    }

    private static String normalizarCodigo(String codigo) {
        String c = texto(codigo, "El código", 64);
        if (!c.matches("\\S+")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El código no puede tener espacios.");
        }
        return c;
    }

    private void insertarCodigo(long negocioId, long productoId, Long presentacionId, String codigo, boolean principal) {
        try {
            jdbc.sql("INSERT INTO codigo_barras (negocio_id, codigo, producto_id, presentacion_id, principal) VALUES (:n, :c, :p, :pr, :principal)")
                    .param("n", negocioId).param("c", codigo).param("p", productoId).param("pr", presentacionId).param("principal", principal).update();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CODIGO_DUPLICADO, "El código " + codigo + " ya está en uso en tu negocio.");
        }
    }

    /** Principal informado o, si no hay, uno interno corto (P000123); los adicionales son opcionales. */
    private void asignarCodigos(long negocioId, long productoId, Long presentacionId, String principal, List<String> adicionales) {
        String codigo = principal == null || principal.isBlank() ? generarCodigoInterno(negocioId) : normalizarCodigo(principal);
        insertarCodigo(negocioId, productoId, presentacionId, codigo, true);
        if (adicionales != null) {
            for (String extra : new LinkedHashSet<>(adicionales)) {
                insertarCodigo(negocioId, productoId, presentacionId, normalizarCodigo(extra), false);
            }
        }
    }

    private String generarCodigoInterno(long negocioId) {
        for (int intento = 0; intento < 100; intento++) {
            long siguiente = jdbc.sql("""
                    INSERT INTO secuencia_codigo (negocio_id, ultimo) VALUES (:n, 1)
                    ON CONFLICT (negocio_id) DO UPDATE SET ultimo = secuencia_codigo.ultimo + 1 RETURNING ultimo
                    """).param("n", negocioId).query(Long.class).single();
            String codigo = String.format("P%06d", siguiente);
            boolean libre = jdbc.sql("SELECT count(*) FROM codigo_barras WHERE negocio_id = :n AND codigo = :c").param("n", negocioId).param("c", codigo)
                    .query(Long.class).single() == 0;
            if (libre) {
                return codigo;
            }
        }
        throw new ErrorNegocio(CodigoError.CONFLICTO, "No se pudo generar un código interno. Inténtalo de nuevo.");
    }

    // ================= Apoyo =================

    private record Bloqueado(long id, BigDecimal precio, long tarifaId, BigDecimal costo, boolean lotes, BigDecimal minimo, Long categoriaId,
            long unidadId, long version) {
    }

    private Bloqueado bloquear(long negocioId, long id) {
        return jdbc.sql("""
                SELECT id, precio_sin_iva, tarifa_iva_id, costo, controla_lotes, stock_minimo, categoria_id, unidad_id, version_objeto
                FROM producto WHERE negocio_id = :n AND id = :id AND NOT eliminado FOR UPDATE
                """).param("n", negocioId).param("id", id)
                .query((rs, i) -> new Bloqueado(rs.getLong(1), rs.getBigDecimal(2), rs.getLong(3), rs.getBigDecimal(4), rs.getBoolean(5), rs.getBigDecimal(6),
                        (Long) rs.getObject(7), rs.getLong(8), rs.getLong(9))).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
    }

    /** El costo solo lo escribe quien puede verlo (RF-34). */
    private static BigDecimal costoPermitido(BigDecimal costo) {
        if (costo == null) {
            return null;
        }
        exigir(Permiso.VER_COSTOS_Y_UTILIDAD);
        BigDecimal c = importe(costo);
        if (c.signum() < 0) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El costo no puede ser negativo.");
        }
        return c;
    }

    private boolean lotesPorDefecto(long negocioId) {
        return jdbc.sql("SELECT controla_lotes_inicial FROM negocio_config WHERE negocio_id = :n").param("n", negocioId).query(Boolean.class).optional().orElse(false);
    }

    private long unidadBase(long negocioId) {
        return jdbc.sql("SELECT id FROM unidad WHERE negocio_id = :n AND es_comun AND lower(abreviatura) = 'u' AND activa").param("n", negocioId)
                .query(Long.class).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.VALIDACION, "Elige la unidad de medida."));
    }

    private long unidadActiva(long negocioId, long unidadId) {
        return jdbc.sql("SELECT id FROM unidad WHERE negocio_id = :n AND id = :id AND activa").param("n", negocioId).param("id", unidadId).query(Long.class)
                .optional().orElseThrow(() -> new ErrorNegocio(CodigoError.VALIDACION, "La unidad de medida no existe o está desactivada."));
    }

    private void categoriaActiva(long negocioId, long categoriaId) {
        jdbc.sql("SELECT id FROM categoria WHERE negocio_id = :n AND id = :id AND activa").param("n", negocioId).param("id", categoriaId).query(Long.class)
                .optional().orElseThrow(() -> new ErrorNegocio(CodigoError.VALIDACION, "La categoría no existe o está desactivada."));
    }
}
