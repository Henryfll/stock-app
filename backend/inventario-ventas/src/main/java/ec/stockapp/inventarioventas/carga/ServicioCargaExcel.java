package ec.stockapp.inventarioventas.carga;

import static ec.stockapp.inventarioventas.comun.Contexto.actor;
import static ec.stockapp.inventarioventas.comun.Contexto.exigir;
import static ec.stockapp.inventarioventas.comun.Contexto.tiene;

import com.fasterxml.jackson.annotation.JsonInclude;
import ec.stockapp.inventarioventas.carga.LectorXlsx.Fila;
import ec.stockapp.inventarioventas.catalogo.ServicioClasificaciones;
import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.inventarioventas.inventario.Motor;
import ec.stockapp.inventarioventas.inventario.Operaciones;
import ec.stockapp.inventarioventas.inventario.ServicioMovimientos;
import ec.stockapp.inventarioventas.inventario.ServicioMovimientos.LineaResuelta;
import ec.stockapp.inventarioventas.producto.Modelo.Datos;
import ec.stockapp.inventarioventas.producto.ServicioProductos;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernel.seguridad.ContextoActual;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Carga inicial de productos y stock con Excel (BE-50..53, RF-20). Validar no guarda nada salvo el registro de la carga; confirmar
 * aplica todo o nada, y volver a subir el mismo archivo no duplica productos ni stock: la clave del producto es su código
 * principal y el stock inicial entra una sola vez por producto, local y lote.
 */
@Service
public class ServicioCargaExcel {

    public static final String LOTE_INICIAL = "INICIAL";
    static final int MAX_POR_HORA = 30;
    private static final DateTimeFormatter DIA_MES_ANIO = DateTimeFormatter.ofPattern("d/M/uuuu");

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FilaResultado(int fila, String codigo, String nombre, String producto, String stock, List<String> errores, List<String> avisos) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Carga(long id, String archivo, String estado, Instant creadaEn, Instant confirmadaEn, int filas, int filasConError, int productosNuevos, int productosExistentes,
            int stockPorCargar, int yaCargados, List<String> categoriasNuevas, List<FilaResultado> resultado) {
    }

    private final JdbcClient jdbc;
    private final Motor motor;
    private final Operaciones ops;
    private final ServicioProductos productos;
    private final ServicioClasificaciones clasificaciones;
    private final ServicioMovimientos movimientos;
    private final Emisor emisor;
    private final JsonMapper json;

    public ServicioCargaExcel(JdbcClient jdbc, Motor motor, Operaciones ops, ServicioProductos productos, ServicioClasificaciones clasificaciones, ServicioMovimientos movimientos,
            Emisor emisor, JsonMapper json) {
        this.jdbc = jdbc;
        this.motor = motor;
        this.ops = ops;
        this.productos = productos;
        this.clasificaciones = clasificaciones;
        this.movimientos = movimientos;
        this.emisor = emisor;
        this.json = json;
    }

    // ================= Plantilla (BE-50) =================

    @Transactional(readOnly = true)
    public byte[] plantilla(long n) {
        exigir(Permiso.CARGA_INICIAL_EXCEL);
        List<String> tarifas = jdbc.sql("SELECT nombre FROM tarifa_iva_ref WHERE activa AND rige_desde <= :hoy ORDER BY porcentaje DESC, nombre").param("hoy", java.sql.Date.valueOf(motor.hoy()))
                .query(String.class).list();
        List<String> unidades = jdbc.sql("SELECT nombre FROM unidad WHERE negocio_id = :n AND activa ORDER BY nombre").param("n", n).query(String.class).list();
        List<String> locales = jdbc.sql("SELECT nombre FROM local WHERE negocio_id = :n AND activo ORDER BY nombre").param("n", n).query(String.class).list();
        List<String> categorias = jdbc.sql("SELECT nombre FROM categoria WHERE negocio_id = :n AND activa ORDER BY nombre").param("n", n).query(String.class).list();
        return PlantillaXlsx.generar(tarifas, unidades, locales, categorias);
    }

    // ================= Análisis =================

    private static final class Plan {
        Fila fila;
        String codigo = "";
        String nombre;
        BigDecimal precio;
        Long tarifaId;
        BigDecimal costo;
        List<String> adicionales = List.of();
        String categoria;
        Long unidadId;
        Long localId;
        BigDecimal cantidad;
        String lote;
        LocalDate caducidad;
        Long productoId;
        boolean nuevo;
        boolean primeraDelProducto;
        boolean controlaLotes;
        String stock = "NINGUNO";
        final List<String> errores = new ArrayList<>();
        final List<String> avisos = new ArrayList<>();
    }

    private record Existente(long productoId, Long presentacionId, boolean eliminado, boolean controlaLotes, String nombre) {
    }

    private record Resultado(List<Plan> planes, Set<String> categoriasNuevas) {
    }

    private Resultado analizar(long n, List<Fila> filas, boolean verCostos) {
        var ctx = ContextoActual.requerido();
        Map<String, Long> tarifas = mapa("SELECT lower(nombre), id FROM tarifa_iva_ref WHERE activa AND rige_desde <= :hoy", Map.of("hoy", java.sql.Date.valueOf(motor.hoy())));
        Map<String, Long> unidades = new HashMap<>();
        jdbc.sql("SELECT id, lower(nombre), lower(abreviatura) FROM unidad WHERE negocio_id = :n AND activa").param("n", n).query((rs, i) -> {
            unidades.put(rs.getString(2), rs.getLong(1));
            unidades.put(rs.getString(3), rs.getLong(1));
            return null;
        }).list();
        Map<String, Long> locales = mapa("SELECT lower(nombre), id FROM local WHERE negocio_id = :n AND activo", Map.of("n", n));
        Map<String, Object[]> categorias = new HashMap<>();
        jdbc.sql("SELECT id, lower(nombre), activa FROM categoria WHERE negocio_id = :n").param("n", n).query((rs, i) -> {
            categorias.put(rs.getString(2), new Object[] {rs.getLong(1), rs.getBoolean(3)});
            return null;
        }).list();
        Long habitual = tarifaHabitual(n);
        boolean lotesPorDefecto = jdbc.sql("SELECT controla_lotes_inicial FROM negocio_config WHERE negocio_id = :n").param("n", n).query(Boolean.class).optional().orElse(false);

        List<Plan> planes = new ArrayList<>();
        Map<String, Plan> definidos = new HashMap<>();      // código principal → primera fila que define el producto
        Map<String, String> codigosEnArchivo = new HashMap<>(); // cualquier código usado en el archivo → código principal dueño
        Set<String> claves = new LinkedHashSet<>();
        Set<String> categoriasNuevas = new LinkedHashSet<>();
        for (Fila f : filas) {
            Plan p = new Plan();
            p.fila = f;
            planes.add(p);
            List<String> c = f.celdas();
            p.nombre = c.get(0);
            p.codigo = c.get(4);
            if (p.codigo.isBlank()) {
                p.errores.add("El código principal es obligatorio.");
                continue;
            }
            if (!p.codigo.matches("\\S{1,64}")) {
                p.errores.add("El código principal no puede tener espacios ni más de 64 caracteres.");
                continue;
            }
            Existente ex = existente(n, p.codigo);
            Plan definido = definidos.get(p.codigo);
            if (ex != null) {
                if (ex.presentacionId() != null) {
                    p.errores.add("Ese código pertenece a una presentación, no a un producto.");
                    continue;
                }
                if (ex.eliminado()) {
                    p.errores.add("Ese código es de un producto eliminado y no se puede reutilizar.");
                    continue;
                }
                p.productoId = ex.productoId();
                p.controlaLotes = ex.controlaLotes();
                p.nombre = ex.nombre();
                p.avisos.add("El producto ya existe: se conservan sus datos.");
            } else if (definido != null) {
                p.nuevo = true;
                p.controlaLotes = definido.controlaLotes;
                if (!c.get(0).isBlank() && !c.get(0).equals(definido.nombre)) {
                    p.avisos.add("Se usa el nombre de la fila " + definido.fila.numero() + ".");
                }
                p.nombre = definido.nombre;
            } else {
                p.nuevo = true;
                p.primeraDelProducto = true;
                p.controlaLotes = lotesPorDefecto;
                definirProducto(n, p, c, tarifas, habitual, unidades, categorias, categoriasNuevas, verCostos, codigosEnArchivo);
                if (p.errores.isEmpty()) {
                    definidos.put(p.codigo, p);
                    codigosEnArchivo.put(p.codigo, p.codigo);
                } else {
                    continue;
                }
            }
            stock(n, p, c, ex, locales, claves, ctx);
        }
        return new Resultado(planes, categoriasNuevas);
    }

    private void definirProducto(long n, Plan p, List<String> c, Map<String, Long> tarifas, Long habitual, Map<String, Long> unidades, Map<String, Object[]> categorias,
            Set<String> categoriasNuevas, boolean verCostos, Map<String, String> codigosEnArchivo) {
        if (p.nombre.isBlank()) {
            p.errores.add("El nombre es obligatorio para un producto nuevo.");
        } else if (p.nombre.length() > 160) {
            p.errores.add("El nombre admite hasta 160 caracteres.");
        }
        p.precio = decimal(c.get(1), "El precio sin IVA", p.errores, true);
        if (p.precio != null && p.precio.signum() < 0) {
            p.errores.add("El precio no puede ser negativo.");
        }
        String tarifa = c.get(2).toLowerCase(Locale.ROOT);
        if (tarifa.isBlank()) {
            if (habitual == null) {
                p.errores.add("No hay una tarifa de IVA vigente: indícala.");
            }
            p.tarifaId = habitual;
        } else if ((p.tarifaId = tarifas.get(tarifa)) == null) {
            p.errores.add("La tarifa de IVA «" + c.get(2) + "» no existe o no está vigente.");
        }
        if (!c.get(3).isBlank()) {
            BigDecimal costo = decimal(c.get(3), "El costo", p.errores, false);
            if (costo != null && costo.signum() < 0) {
                p.errores.add("El costo no puede ser negativo.");
            } else if (!verCostos) {
                p.avisos.add("No tienes permiso para cargar costos: se ignora.");
            } else {
                p.costo = costo;
            }
        }
        if (!c.get(5).isBlank()) {
            List<String> extra = new ArrayList<>();
            for (String x : c.get(5).split(",")) {
                String t = x.trim();
                if (t.isEmpty() || t.equals(p.codigo)) {
                    continue;
                }
                if (!t.matches("\\S{1,64}")) {
                    p.errores.add("El código adicional «" + t + "» no es válido.");
                } else if (existente(n, t) != null) {
                    p.errores.add("El código adicional «" + t + "» ya lo usa otro producto.");
                } else if (codigosEnArchivo.containsKey(t)) {
                    p.errores.add("El código adicional «" + t + "» ya se usó en otra fila.");
                } else if (!extra.contains(t)) {
                    extra.add(t);
                }
            }
            p.adicionales = extra;
            if (existente(n, p.codigo) == null && codigosEnArchivo.containsKey(p.codigo)) {
                p.errores.add("Ese código ya se usó como código adicional en otra fila.");
            }
            extra.forEach(x -> codigosEnArchivo.put(x, p.codigo));
        } else if (codigosEnArchivo.containsKey(p.codigo)) {
            p.errores.add("Ese código ya se usó como código adicional en otra fila.");
        }
        if (!c.get(6).isBlank()) {
            String nombre = c.get(6);
            Object[] cat = categorias.get(nombre.toLowerCase(Locale.ROOT));
            if (cat == null) {
                p.categoria = nombre;
                categoriasNuevas.add(nombre);
                p.avisos.add("La categoría «" + nombre + "» no existe: se creará.");
            } else if (!(Boolean) cat[1]) {
                p.errores.add("La categoría «" + nombre + "» está desactivada.");
            } else {
                p.categoria = nombre;
            }
        }
        if (!c.get(7).isBlank() && (p.unidadId = unidades.get(c.get(7).toLowerCase(Locale.ROOT))) == null) {
            p.errores.add("La unidad «" + c.get(7) + "» no existe o está desactivada.");
        }
    }

    private void stock(long n, Plan p, List<String> c, Existente ex, Map<String, Long> locales, Set<String> claves, ec.stockapp.kernel.seguridad.ContextoUsuario ctx) {
        if (c.get(9).isBlank()) {
            if (!c.get(10).isBlank() || !c.get(11).isBlank() || !c.get(8).isBlank()) {
                p.avisos.add("Sin cantidad no se carga stock: se ignoran local, lote y caducidad.");
            }
            return;
        }
        BigDecimal q = decimal(c.get(9), "La cantidad", p.errores, true);
        if (q != null && q.signum() <= 0) {
            p.errores.add("La cantidad debe ser mayor que cero.");
        }
        String local = c.get(8).toLowerCase(Locale.ROOT);
        if (local.isBlank()) {
            if (locales.size() == 1) {
                p.localId = locales.values().iterator().next();
            } else {
                p.errores.add("Indica el local: el negocio tiene varios.");
            }
        } else if ((p.localId = locales.get(local)) == null) {
            p.errores.add("El local «" + c.get(8) + "» no existe o está desactivado.");
        }
        if (p.localId != null && !ctx.esDueno() && !ctx.puedeOperarEnLocal(p.localId)) {
            p.errores.add("No tienes asignado el local «" + c.get(8) + "».");
        }
        if (p.controlaLotes) {
            p.lote = c.get(10).isBlank() ? LOTE_INICIAL : c.get(10);
            if (p.lote.length() > 60) {
                p.errores.add("El lote admite hasta 60 caracteres.");
            }
            if (!c.get(11).isBlank()) {
                p.caducidad = fecha(c.get(11), p.errores);
            }
        } else if (!c.get(10).isBlank() || !c.get(11).isBlank()) {
            p.avisos.add("Este producto no controla lotes: se ignoran el lote y la caducidad.");
        }
        if (q == null || !p.errores.isEmpty() || p.localId == null) {
            return;
        }
        p.cantidad = q;
        String clave = p.codigo + "|" + p.localId + "|" + (p.lote == null ? "" : p.lote);
        if (!claves.add(clave)) {
            p.errores.add("Esta combinación de producto, local y lote ya aparece en otra fila.");
            return;
        }
        p.stock = "CARGAR";
        if (ex != null) {
            Object[] lote = jdbc.sql("SELECT id, caducidad FROM lote WHERE negocio_id = :n AND producto_id = :p AND " + (p.controlaLotes ? "codigo = :c AND NOT implicito" : "implicito"))
                    .param("n", n).param("p", ex.productoId()).param("c", p.lote).query((rs, i) -> new Object[] {rs.getLong(1), rs.getDate(2)}).optional().orElse(null);
            if (lote != null) {
                boolean ya = jdbc.sql("SELECT EXISTS (SELECT 1 FROM stock_inicial WHERE negocio_id = :n AND producto_id = :p AND local_id = :l AND lote_id = :lote)").param("n", n)
                        .param("p", ex.productoId()).param("l", p.localId).param("lote", lote[0]).query(Boolean.class).single();
                if (ya) {
                    p.stock = "YA_CARGADO";
                    p.avisos.add("Ya tenía stock inicial en ese local y lote: se ignora la cantidad.");
                } else if (p.caducidad != null && (lote[1] == null || !((java.sql.Date) lote[1]).toLocalDate().equals(p.caducidad))) {
                    p.errores.add("El lote «" + p.lote + "» ya existe con otra fecha de caducidad.");
                }
            }
        }
    }

    private Existente existente(long n, String codigo) {
        return jdbc.sql("""
                SELECT p.id, cb.presentacion_id, p.eliminado, p.controla_lotes, p.nombre FROM codigo_barras cb JOIN producto p ON p.negocio_id = cb.negocio_id AND p.id = cb.producto_id
                WHERE cb.negocio_id = :n AND cb.codigo = :c
                """).param("n", n).param("c", codigo).query((rs, i) -> new Existente(rs.getLong(1), (Long) rs.getObject(2), rs.getBoolean(3), rs.getBoolean(4), rs.getString(5))).optional()
                .orElse(null);
    }

    private Long tarifaHabitual(long n) {
        Long usada = jdbc.sql("""
                SELECT p.tarifa_iva_id FROM producto p JOIN tarifa_iva_ref t ON t.id = p.tarifa_iva_id AND t.activa AND t.rige_desde <= :hoy
                WHERE p.negocio_id = :n AND NOT p.eliminado GROUP BY p.tarifa_iva_id ORDER BY count(*) DESC, p.tarifa_iva_id LIMIT 1
                """).param("n", n).param("hoy", java.sql.Date.valueOf(motor.hoy())).query(Long.class).optional().orElse(null);
        if (usada != null) {
            return usada;
        }
        return jdbc.sql("SELECT id FROM tarifa_iva_ref WHERE activa AND rige_desde <= :hoy AND clase = 'GRAVADA' ORDER BY rige_desde DESC, porcentaje DESC LIMIT 1")
                .param("hoy", java.sql.Date.valueOf(motor.hoy())).query(Long.class).optional().orElse(null);
    }

    private Map<String, Long> mapa(String sql, Map<String, Object> params) {
        var q = jdbc.sql(sql);
        for (var e : params.entrySet()) {
            q = q.param(e.getKey(), e.getValue());
        }
        Map<String, Long> m = new HashMap<>();
        q.query((rs, i) -> {
            m.put(rs.getString(1), rs.getLong(2));
            return null;
        }).list();
        return m;
    }

    private static BigDecimal decimal(String texto, String campo, List<String> errores, boolean obligatorio) {
        if (texto == null || texto.isBlank()) {
            if (obligatorio) {
                errores.add(campo + " es obligatorio.");
            }
            return null;
        }
        String t = texto.trim();
        if (t.contains(",") && !t.contains(".")) {
            t = t.replace(',', '.');
        }
        try {
            BigDecimal v = new BigDecimal(t);
            if (v.stripTrailingZeros().scale() > 2) {
                errores.add(campo + " admite hasta 2 decimales.");
                return null;
            }
            if (v.abs().compareTo(new BigDecimal("999999999999")) > 0) {
                errores.add(campo + " es demasiado grande.");
                return null;
            }
            return v.setScale(2, java.math.RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            errores.add(campo + " no es un número.");
            return null;
        }
    }

    private static LocalDate fecha(String texto, List<String> errores) {
        try {
            return LocalDate.parse(texto);
        } catch (DateTimeParseException a) {
            try {
                return LocalDate.parse(texto, DIA_MES_ANIO);
            } catch (DateTimeParseException b) {
                errores.add("La fecha de caducidad «" + texto + "» no es válida: usa aaaa-mm-dd.");
                return null;
            }
        }
    }

    // ================= Validar (BE-51) =================

    @Transactional
    public Carga validar(long n, String archivo, byte[] bytes) {
        exigir(Permiso.CARGA_INICIAL_EXCEL);
        long recientes = jdbc.sql("SELECT count(*) FROM carga_excel WHERE negocio_id = :n AND creado_en > now() - interval '1 hour'").param("n", n).query(Long.class).single();
        if (recientes >= MAX_POR_HORA) {
            throw new ErrorNegocio(CodigoError.DEMASIADAS_PETICIONES, "Ya subiste " + MAX_POR_HORA + " archivos en la última hora. Espera un poco.");
        }
        List<Fila> filas = LectorXlsx.leer(bytes);
        if (filas.isEmpty()) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El archivo no tiene filas de datos debajo del encabezado.");
        }
        Resultado r = analizar(n, filas, tiene(Permiso.VER_COSTOS_Y_UTILIDAD));
        Carga vista = vista(0, archivo, null, null, r, false);
        String estado = vista.filasConError() > 0 ? "CON_ERRORES" : "VALIDADA";
        long id = jdbc.sql("""
                INSERT INTO carga_excel (negocio_id, archivo, huella, estado, filas, datos, resultado, creado_por)
                VALUES (:n, :a, :h, :e, :f, CAST(:d AS jsonb), CAST(:r AS jsonb), :u) RETURNING id
                """).param("n", n).param("a", nombreSeguro(archivo)).param("h", sha256(bytes)).param("e", estado).param("f", filas.size()).param("d", json.writeValueAsString(filas))
                .param("r", json.writeValueAsString(vista)).param("u", actor()).query(Long.class).single();
        return new Carga(id, nombreSeguro(archivo), estado, Instant.now(), null, vista.filas(), vista.filasConError(), vista.productosNuevos(), vista.productosExistentes(),
                vista.stockPorCargar(), vista.yaCargados(), vista.categoriasNuevas(), vista.resultado());
    }

    private static String nombreSeguro(String archivo) {
        String a = archivo == null || archivo.isBlank() ? "carga.xlsx" : archivo.replaceAll("[\\p{Cntrl}/\\\\]", "_");
        return a.length() > 120 ? a.substring(a.length() - 120) : a;
    }

    private static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Carga vista(long id, String archivo, Instant creada, Instant confirmada, Resultado r, boolean aplicado) {
        List<FilaResultado> filas = new ArrayList<>();
        int errores = 0;
        int nuevos = 0;
        int existentes = 0;
        int porCargar = 0;
        int ya = 0;
        Set<String> contados = new LinkedHashSet<>();
        for (Plan p : r.planes()) {
            boolean error = !p.errores.isEmpty();
            errores += error ? 1 : 0;
            if (!error && contados.add(p.codigo)) {
                if (p.nuevo) {
                    nuevos++;
                } else {
                    existentes++;
                }
            }
            if (!error && p.stock.equals("CARGAR")) {
                porCargar++;
            } else if (!error && p.stock.equals("YA_CARGADO")) {
                ya++;
            }
            filas.add(new FilaResultado(p.fila.numero(), p.codigo, p.nombre == null || p.nombre.isBlank() ? null : p.nombre, error ? "ERROR" : p.nuevo ? "NUEVO" : "EXISTENTE",
                    error ? "NINGUNO" : aplicado && p.stock.equals("CARGAR") ? "CARGADO" : p.stock, p.errores, p.avisos));
        }
        return new Carga(id, archivo, null, creada, confirmada, r.planes().size(), errores, nuevos, existentes, porCargar, ya, new ArrayList<>(r.categoriasNuevas()), filas);
    }

    // ================= Confirmar (BE-52, BE-53) =================

    /** Aplica lo validado, de nuevo contra el estado de hoy: todo o nada. Confirmar dos veces devuelve el mismo resultado. */
    public Carga confirmar(long n, long cargaId) {
        exigir(Permiso.CARGA_INICIAL_EXCEL);
        long usuario = actor();
        return motor.transaccion(() -> {
            var fila = jdbc.sql("SELECT archivo, estado, datos::text, creado_en, confirmada_en FROM carga_excel WHERE negocio_id = :n AND id = :id FOR UPDATE").param("n", n).param("id", cargaId)
                    .query((rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant(), rs.getTimestamp(5)}).optional()
                    .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
            if ("CONFIRMADA".equals(fila[1])) {
                return ver(n, cargaId);
            }
            if ("CON_ERRORES".equals(fila[1])) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "La carga tiene errores: corrige el archivo y vuelve a subirlo.");
            }
            List<Fila> filas = json.readValue((String) fila[2], new TypeReference<List<Fila>>() {
            });
            Resultado r = analizar(n, filas, tiene(Permiso.VER_COSTOS_Y_UTILIDAD));
            if (r.planes().stream().anyMatch(p -> !p.errores.isEmpty())) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Los datos cambiaron desde la validación y ahora hay errores: vuelve a validar el archivo.");
            }
            // 1. Categorías que no existían.
            Map<String, Long> categorias = new HashMap<>();
            for (String nombre : r.categoriasNuevas()) {
                categorias.put(nombre.toLowerCase(Locale.ROOT), clasificaciones.crearCategoria(n, usuario, nombre).id());
            }
            // 2. Productos nuevos, una vez por código.
            Map<String, Long> creados = new HashMap<>();
            for (Plan p : r.planes()) {
                if (p.nuevo && p.primeraDelProducto) {
                    Long categoriaId = p.categoria == null ? null : categorias.containsKey(p.categoria.toLowerCase(Locale.ROOT)) ? categorias.get(p.categoria.toLowerCase(Locale.ROOT))
                            : jdbc.sql("SELECT id FROM categoria WHERE negocio_id = :n AND lower(nombre) = lower(:c)").param("n", n).param("c", p.categoria).query(Long.class).single();
                    var creado = productos.crear(n, usuario, new Datos(p.nombre, p.precio, p.tarifaId, p.costo, categoriaId, p.unidadId, null, null, null, p.codigo, p.adicionales, null));
                    creados.put(p.codigo, creado.id());
                }
            }
            for (Plan p : r.planes()) {
                if (p.nuevo) {
                    p.productoId = creados.get(p.codigo);
                }
            }
            // 3. Stock inicial: un documento por local, líneas por producto ascendente.
            Map<Long, List<Plan>> porLocal = new LinkedHashMap<>();
            for (Plan p : r.planes()) {
                if (p.stock.equals("CARGAR")) {
                    porLocal.computeIfAbsent(p.localId, k -> new ArrayList<>()).add(p);
                }
            }
            for (var e : porLocal.entrySet()) {
                long local = e.getKey();
                List<Plan> lineas = e.getValue();
                lineas.sort(Comparator.comparingLong((Plan p) -> p.productoId));
                UUID op = UUID.nameUUIDFromBytes(("carga:" + n + ":" + cargaId + ":" + local).getBytes(StandardCharsets.UTF_8));
                long doc = motor.abrirDocumento(n, op, "ENTRADA", local, null, "Stock inicial (carga " + cargaId + ")", null, null, usuario)
                        .orElseThrow(() -> new ErrorNegocio(CodigoError.CONFLICTO, "Esta carga ya se aplicó."));
                for (Plan p : lineas) {
                    var prod = ops.producto(n, p.productoId);
                    BigDecimal costo = p.costo;
                    long lote = movimientos.aplicarEntrada(n, doc, local, new LineaResuelta(prod, null, p.cantidad, p.cantidad, costo, p.lote, p.caducidad, null), usuario, "Stock inicial");
                    jdbc.sql("INSERT INTO stock_inicial (negocio_id, producto_id, local_id, lote_id, carga_id, documento_id) VALUES (:n, :p, :l, :lote, :c, :d)").param("n", n)
                            .param("p", p.productoId).param("l", local).param("lote", lote).param("c", cargaId).param("d", doc).update();
                }
            }
            Carga resultado = vista(cargaId, (String) fila[0], (Instant) fila[3], Instant.now(), r, true);
            jdbc.sql("UPDATE carga_excel SET estado = 'CONFIRMADA', confirmada_en = now(), resultado = CAST(:r AS jsonb) WHERE negocio_id = :n AND id = :id")
                    .param("r", json.writeValueAsString(resultado)).param("n", n).param("id", cargaId).update();
            emisor.accion(n, usuario, "CARGA_INICIAL_CONFIRMADA", Map.of("cargaId", cargaId, "productosNuevos", resultado.productosNuevos(), "stockCargado", resultado.stockPorCargar(),
                    "categoriasNuevas", resultado.categoriasNuevas().size()));
            return ver(n, cargaId);
        });
    }

    // ================= Consulta =================

    @Transactional(readOnly = true)
    public Carga ver(long n, long id) {
        exigir(Permiso.CARGA_INICIAL_EXCEL);
        var fila = jdbc.sql("SELECT archivo, estado, resultado::text, creado_en, confirmada_en FROM carga_excel WHERE negocio_id = :n AND id = :id").param("n", n).param("id", id)
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant(), rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant()})
                .optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        Carga guardada = json.readValue((String) fila[2], Carga.class);
        return new Carga(id, (String) fila[0], (String) fila[1], (Instant) fila[3], (Instant) fila[4], guardada.filas(), guardada.filasConError(), guardada.productosNuevos(),
                guardada.productosExistentes(), guardada.stockPorCargar(), guardada.yaCargados(), guardada.categoriasNuevas(), guardada.resultado());
    }

    @Transactional(readOnly = true)
    public List<Carga> listar(long n) {
        exigir(Permiso.CARGA_INICIAL_EXCEL);
        return jdbc.sql("SELECT id FROM carga_excel WHERE negocio_id = :n ORDER BY id DESC LIMIT 50").param("n", n).query(Long.class).list().stream().map(id -> {
            Carga c = ver(n, id);
            return new Carga(c.id(), c.archivo(), c.estado(), c.creadaEn(), c.confirmadaEn(), c.filas(), c.filasConError(), c.productosNuevos(), c.productosExistentes(), c.stockPorCargar(),
                    c.yaCargados(), c.categoriasNuevas(), null);
        }).toList();
    }

    /** §9.4: las cargas validadas que nadie confirmó se depuran a los 30 días. Las confirmadas se quedan: son la huella del stock inicial. */
    @org.springframework.scheduling.annotation.Scheduled(cron = "${stockapp.cargas.purga-cron:0 30 3 * * *}")
    @Transactional
    public int purgar() {
        return jdbc.sql("DELETE FROM carga_excel WHERE estado <> 'CONFIRMADA' AND creado_en < now() - interval '30 days'").update();
    }
}
