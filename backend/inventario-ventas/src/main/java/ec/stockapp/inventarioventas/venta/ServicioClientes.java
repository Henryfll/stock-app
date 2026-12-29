package ec.stockapp.inventarioventas.venta;

import static ec.stockapp.inventarioventas.comun.Contexto.actor;
import static ec.stockapp.inventarioventas.comun.Contexto.exigir;
import static ec.stockapp.inventarioventas.comun.Contexto.opcional;
import static ec.stockapp.inventarioventas.comun.Contexto.texto;

import ec.stockapp.inventarioventas.comun.Pagina;
import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.inventarioventas.venta.VistasVentas.Cliente;
import ec.stockapp.inventarioventas.venta.VistasVentas.DatosCliente;
import ec.stockapp.inventarioventas.venta.VistasVentas.ResumenVenta;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernel.validadores.Cedula;
import ec.stockapp.kernel.validadores.Ruc;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Clientes del negocio (BE-79): comunes a todos sus locales, con identificación única y desactivación en lugar de borrado. */
@Service
public class ServicioClientes {

    private static final Pattern CORREO = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PASAPORTE = Pattern.compile("^[A-Za-z0-9]{3,20}$");

    private final JdbcClient jdbc;
    private final Emisor emisor;

    public ServicioClientes(JdbcClient jdbc, Emisor emisor) {
        this.jdbc = jdbc;
        this.emisor = emisor;
    }

    private record Normalizado(String nombre, String tipo, String identificacion, String correo, String telefono, String direccion) {
    }

    private Normalizado normalizar(DatosCliente d) {
        String nombre = texto(d.nombre(), "El nombre", 120);
        String ident = opcional(d.identificacion(), "La identificación", 20);
        String tipo = d.tipoIdentificacion() == null || d.tipoIdentificacion().isBlank() ? null : d.tipoIdentificacion().trim().toUpperCase(Locale.ROOT);
        if ((ident == null) != (tipo == null)) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Indica el tipo y el número de identificación, o ninguno de los dos.");
        }
        if (tipo != null) {
            switch (tipo) {
                case "CEDULA" -> {
                    if (!Cedula.esValida(ident)) {
                        throw new ErrorNegocio(CodigoError.VALIDACION, "La cédula no es válida.");
                    }
                }
                case "RUC" -> {
                    if (!Ruc.esValido(ident)) {
                        throw new ErrorNegocio(CodigoError.RUC_INVALIDO);
                    }
                }
                case "PASAPORTE" -> {
                    if (!PASAPORTE.matcher(ident).matches()) {
                        throw new ErrorNegocio(CodigoError.VALIDACION, "El pasaporte debe tener de 3 a 20 letras o números.");
                    }
                }
                default -> throw new ErrorNegocio(CodigoError.VALIDACION, "El tipo de identificación debe ser CEDULA, RUC o PASAPORTE.");
            }
        }
        String correo = opcional(d.correo(), "El correo", 160);
        if (correo != null && !CORREO.matcher(correo).matches()) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El correo no es válido.");
        }
        return new Normalizado(nombre, tipo, ident, correo, opcional(d.telefono(), "El teléfono", 30), opcional(d.direccion(), "La dirección", 250));
    }

    @Transactional
    public Cliente crear(long n, DatosCliente d) {
        exigir(Permiso.GESTIONAR_CLIENTES);
        Normalizado c = normalizar(d);
        try {
            long id = jdbc.sql("""
                    INSERT INTO cliente (negocio_id, nombre, tipo_identificacion, identificacion, correo, telefono, direccion) VALUES (:n, :nombre, :tipo, :ident, :correo, :tel, :dir) RETURNING id
                    """).param("n", n).param("nombre", c.nombre()).param("tipo", c.tipo()).param("ident", c.identificacion()).param("correo", c.correo()).param("tel", c.telefono())
                    .param("dir", c.direccion()).query(Long.class).single();
            return ficha(n, id, false);
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe un cliente con esa identificación.");
        }
    }

    @Transactional
    public Cliente editar(long n, long id, DatosCliente d) {
        exigir(Permiso.GESTIONAR_CLIENTES);
        Normalizado c = normalizar(d);
        try {
            int filas = jdbc.sql("""
                    UPDATE cliente SET nombre = :nombre, tipo_identificacion = :tipo, identificacion = :ident, correo = :correo, telefono = :tel, direccion = :dir,
                           version_objeto = version_objeto + 1 WHERE negocio_id = :n AND id = :id
                    """).param("n", n).param("id", id).param("nombre", c.nombre()).param("tipo", c.tipo()).param("ident", c.identificacion()).param("correo", c.correo())
                    .param("tel", c.telefono()).param("dir", c.direccion()).update();
            if (filas == 0) {
                throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
            }
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe un cliente con esa identificación.");
        }
        return ficha(n, id, false);
    }

    @Transactional
    public Cliente cambiarEstado(long n, long id, boolean activo) {
        exigir(Permiso.DESACTIVAR_CLIENTES);
        int filas = jdbc.sql("UPDATE cliente SET activo = :a, version_objeto = version_objeto + 1 WHERE negocio_id = :n AND id = :id").param("a", activo).param("n", n).param("id", id).update();
        if (filas == 0) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        emisor.accion(n, actor(), activo ? "CLIENTE_ACTIVADO" : "CLIENTE_DESACTIVADO", Map.of("clienteId", id));
        return ficha(n, id, false);
    }

    @Transactional(readOnly = true)
    public Cliente ver(long n, long id) {
        exigir(Permiso.GESTIONAR_CLIENTES);
        return ficha(n, id, true);
    }

    private Cliente ficha(long n, long id, boolean historial) {
        var c = jdbc.sql("SELECT nombre, tipo_identificacion, identificacion, correo, telefono, direccion, activo FROM cliente WHERE negocio_id = :n AND id = :id").param("n", n).param("id", id)
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getBoolean(7)}).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        List<ResumenVenta> ventas = null;
        if (historial) {
            ventas = jdbc.sql("""
                    SELECT v.id, v.numero, v.fecha, v.local_id, NULL, fp.nombre, v.vendedor_id, v.total, a.venta_id IS NOT NULL,
                           coalesce((SELECT sum(dl.base + dl.iva) FROM devolucion d JOIN devolucion_linea dl ON dl.negocio_id = d.negocio_id AND dl.devolucion_id = d.id
                                     WHERE d.negocio_id = v.negocio_id AND d.venta_id = v.id), 0)
                    FROM venta v LEFT JOIN forma_pago_ref fp ON fp.id = v.forma_pago_id LEFT JOIN venta_anulacion a ON a.negocio_id = v.negocio_id AND a.venta_id = v.id
                    WHERE v.negocio_id = :n AND v.cliente_id = :c ORDER BY v.id DESC LIMIT 50
                    """).param("n", n).param("c", id).query((rs, i) -> new ResumenVenta(rs.getLong(1), rs.getLong(2), rs.getTimestamp(3).toInstant(), rs.getLong(4), (String) c[0], rs.getString(6),
                            rs.getLong(7), rs.getBigDecimal(8), rs.getBoolean(9), rs.getBigDecimal(10))).list();
        }
        return new Cliente(id, (String) c[0], (String) c[1], (String) c[2], (String) c[3], (String) c[4], (String) c[5], (Boolean) c[6], ventas, null);
    }

    @Transactional(readOnly = true)
    public Pagina<Cliente> listar(long n, String q, boolean soloActivos, int pagina, int tamano) {
        exigir(Permiso.GESTIONAR_CLIENTES);
        int tam = Math.max(1, Math.min(tamano, 100));
        int pag = Math.max(0, pagina);
        boolean texto = q != null && !q.isBlank();
        String patron = texto ? "%" + java.text.Normalizer.normalize(q.trim().toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" : null;
        String desde = " FROM cliente WHERE negocio_id = :n" + (soloActivos ? " AND activo" : "")
                + (texto ? " AND (translate(lower(nombre), 'áéíóúüñ', 'aeiouun') LIKE :patron OR lower(identificacion) LIKE :patron)" : "");
        var lista = jdbc.sql("SELECT id " + desde + " ORDER BY translate(lower(nombre), 'áéíóúüñ', 'aeiouun'), id LIMIT :lim OFFSET :off").param("n", n).param("lim", tam).param("off", (long) pag * tam);
        var cuenta = jdbc.sql("SELECT count(*) " + desde).param("n", n);
        if (texto) {
            lista = lista.param("patron", patron);
            cuenta = cuenta.param("patron", patron);
        }
        List<Cliente> items = lista.query(Long.class).list().stream().map(id -> ficha(n, id, false)).toList();
        return new Pagina<>(items, cuenta.query(Long.class).single(), pag, tam);
    }
}
