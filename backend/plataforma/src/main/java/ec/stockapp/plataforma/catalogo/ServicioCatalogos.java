package ec.stockapp.plataforma.catalogo;

import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.plataforma.eventos.Emisor;
import ec.stockapp.plataforma.registro.RegistroAdmin;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Catálogos globales (BE-23): tarifas de IVA, formas de pago, tipos de negocio y contacto de soporte. Cada cambio sube
 * la versión del objeto, queda en el registro del administrador y se publica completo para que los consumidores
 * conserven solo la versión más alta.
 */
@Service
public class ServicioCatalogos {

    public record Tarifa(long id, String nombre, String clase, BigDecimal porcentaje, LocalDate rigeDesde, boolean activa,
            Long reemplazadaPor, long versionObjeto) {
    }

    public record FormaPago(long id, String nombre, boolean activa, long versionObjeto) {
    }

    public record TipoNegocio(long id, String nombre, boolean controlaLotes, boolean activo, List<String> categorias, long versionObjeto) {
    }

    public record Contacto(String telefono, String whatsapp) {
    }

    private static final Set<String> CLASES = Set.of("GRAVADA", "CERO", "EXENTO", "NO_OBJETO");

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final RegistroAdmin registro;
    private final Emisor emisor;
    private final ec.stockapp.plataforma.integracion.ClienteInventario inventario;
    private final ec.stockapp.plataforma.integracion.ClienteIdentidad identidad;

    public ServicioCatalogos(JdbcClient jdbc, TransactionTemplate tx, RegistroAdmin registro, Emisor emisor,
            ec.stockapp.plataforma.integracion.ClienteInventario inventario, ec.stockapp.plataforma.integracion.ClienteIdentidad identidad) {
        this.inventario = inventario;
        this.identidad = identidad;
        this.jdbc = jdbc;
        this.tx = tx;
        this.registro = registro;
        this.emisor = emisor;
    }

    // ---------- Tarifas de IVA ----------

    public List<Tarifa> tarifas() {
        return jdbc.sql("SELECT * FROM tarifa_iva ORDER BY activa DESC, porcentaje DESC, id")
                .query((rs, i) -> tarifa(rs)).list();
    }

    private static Tarifa tarifa(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Tarifa(rs.getLong("id"), rs.getString("nombre"), rs.getString("clase"), rs.getBigDecimal("porcentaje"),
                rs.getDate("rige_desde").toLocalDate(), rs.getBoolean("activa"), (Long) rs.getObject("reemplazada_por"),
                rs.getLong("version_objeto"));
    }

    private Tarifa tarifa(long id) {
        return jdbc.sql("SELECT * FROM tarifa_iva WHERE id = :id").param("id", id).query((rs, i) -> tarifa(rs)).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static Map<String, Object> datos(Tarifa t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.id());
        m.put("nombre", t.nombre());
        m.put("clase", t.clase());
        m.put("porcentaje", t.porcentaje());
        m.put("rigeDesde", t.rigeDesde().toString());
        m.put("activa", t.activa());
        m.put("reemplazadaPor", t.reemplazadaPor());
        return m;
    }

    public Tarifa crearTarifa(long admin, String nombre, String clase, BigDecimal porcentaje, LocalDate rigeDesde) {
        validarTarifa(nombre, clase, porcentaje, rigeDesde);
        try {
            return tx.execute(e -> {
                long id = jdbc.sql("INSERT INTO tarifa_iva (nombre, clase, porcentaje, rige_desde) VALUES (:n, :c, :p, :d) RETURNING id")
                        .param("n", nombre.trim()).param("c", clase).param("p", porcentaje.setScale(2, RoundingMode.HALF_UP))
                        .param("d", java.sql.Date.valueOf(rigeDesde)).query(Long.class).single();
                Tarifa t = tarifa(id);
                registro.registrar(admin, "TARIFA_IVA_CREADA", null, null, null, datos(t));
                emisor.catalogo(TiposEvento.TARIFA_IVA_CAMBIADA, t.versionObjeto(), datos(t));
                return t;
            });
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe una tarifa con ese nombre.");
        }
    }

    private static void validarTarifa(String nombre, String clase, BigDecimal porcentaje, LocalDate rigeDesde) {
        if (nombre == null || nombre.isBlank() || clase == null || !CLASES.contains(clase) || porcentaje == null || rigeDesde == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Completa el nombre, la clase, el porcentaje y la fecha desde la que rige.");
        }
        boolean gravada = "GRAVADA".equals(clase);
        if (gravada ? porcentaje.signum() <= 0 || porcentaje.compareTo(BigDecimal.valueOf(100)) > 0 : porcentaje.signum() != 0) {
            throw new ErrorNegocio(CodigoError.VALIDACION, gravada ? "El porcentaje debe estar entre 0 y 100." : "Esta clase de tarifa lleva 0 %.");
        }
    }

    public Tarifa actualizarTarifa(long admin, long id, String nombre, BigDecimal porcentaje, LocalDate rigeDesde) {
        try {
            return tx.execute(e -> {
                Tarifa antes = tarifa(id);
                if (!antes.activa()) {
                    throw new ErrorNegocio(CodigoError.CONFLICTO, "La tarifa está inactiva.");
                }
                String n = nombre == null ? antes.nombre() : nombre;
                BigDecimal p = porcentaje == null ? antes.porcentaje() : porcentaje;
                LocalDate d = rigeDesde == null ? antes.rigeDesde() : rigeDesde;
                validarTarifa(n, antes.clase(), p, d);
                jdbc.sql("UPDATE tarifa_iva SET nombre = :n, porcentaje = :p, rige_desde = :d, version_objeto = version_objeto + 1 WHERE id = :id")
                        .param("n", n.trim()).param("p", p.setScale(2, RoundingMode.HALF_UP)).param("d", java.sql.Date.valueOf(d))
                        .param("id", id).update();
                Tarifa despues = tarifa(id);
                registro.registrar(admin, "TARIFA_IVA_CAMBIADA", null, null, datos(antes), datos(despues));
                emisor.catalogo(TiposEvento.TARIFA_IVA_CAMBIADA, despues.versionObjeto(), datos(despues));
                return despues;
            });
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe una tarifa con ese nombre.");
        }
    }

    public record Impacto(long productos, long negocios, boolean aviso, String mensaje) {
    }

    /** Vista previa de AD-51: a cuántos productos afecta desactivar la tarifa. Solo lee. */
    public Impacto impactoDeDesactivar(long id) {
        tarifa(id);
        var i = inventario.impactoDeTarifa(id);
        return new Impacto(i.productos(), i.negocios(), true, "Los productos que usan esta tarifa pasarán a la que elijas como reemplazo. "
                + "Afecta a " + i.productos() + " producto(s) de " + i.negocios() + " negocio(s), que serán notificados. Las ventas ya registradas no cambian.");
    }

    /** Desactiva una tarifa indicando cuál la reemplaza (regla 23): la reemplazante es obligatoria y debe estar activa. */
    public Tarifa desactivarTarifa(long admin, long id, Long reemplazadaPor) {
        // Antes del cambio, mientras los productos aún usan la tarifa: de ahí salen los negocios a avisar.
        List<Long> afectados = List.of();
        try {
            if (tarifa(id).activa()) {
                afectados = inventario.impactoDeTarifa(id).negocioIds();
            }
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(ServicioCatalogos.class).warn("No se pudo consultar los negocios afectados por la tarifa {}", id, e);
        }
        Tarifa resultado = desactivar(admin, id, reemplazadaPor);
        if (!afectados.isEmpty() && !resultado.activa()) {
            avisarReemplazo(afectados, tarifa(id), tarifa(resultado.reemplazadaPor()));
        }
        return resultado;
    }

    /** Mejor esfuerzo: la tarifa ya cambió y quedó registrada; un negocio cuyo aviso falla se anota y se sigue con el resto. */
    private void avisarReemplazo(List<Long> negocios, Tarifa anterior, Tarifa nueva) {
        for (long negocio : negocios) {
            try {
                var duenos = identidad.duenos(negocio).stream().filter(ec.stockapp.plataforma.integracion.ClienteIdentidad.DuenoActual::activa).toList();
                tx.executeWithoutResult(e -> duenos.forEach(d -> emisor.correo(negocio, "tarifa-iva-reemplazada", d.correo(),
                        java.util.Map.of("anterior", anterior.nombre(), "nueva", nueva.nombre()))));
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(ServicioCatalogos.class).warn("No se pudo avisar al negocio {} del reemplazo de la tarifa", negocio, e);
            }
        }
    }

    private Tarifa desactivar(long admin, long id, Long reemplazadaPor) {
        return tx.execute(e -> {
            Tarifa antes = tarifa(id);
            if (!antes.activa()) {
                return antes;
            }
            if (reemplazadaPor == null || reemplazadaPor == id) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "Elige la tarifa que reemplaza a esta.");
            }
            Tarifa nueva = tarifa(reemplazadaPor);
            if (!nueva.activa()) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "La tarifa que reemplaza debe estar activa.");
            }
            jdbc.sql("UPDATE tarifa_iva SET activa = false, reemplazada_por = :r, version_objeto = version_objeto + 1 WHERE id = :id")
                    .param("r", reemplazadaPor).param("id", id).update();
            Tarifa despues = tarifa(id);
            registro.registrar(admin, "TARIFA_IVA_DESACTIVADA", null, null, datos(antes), datos(despues));
            emisor.catalogo(TiposEvento.TARIFA_IVA_REEMPLAZADA, despues.versionObjeto(), datos(despues));
            return despues;
        });
    }

    // ---------- Formas de pago ----------

    public List<FormaPago> formasDePago() {
        return jdbc.sql("SELECT * FROM forma_pago ORDER BY activa DESC, id").query((rs, i) -> forma(rs)).list();
    }

    private static FormaPago forma(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new FormaPago(rs.getLong("id"), rs.getString("nombre"), rs.getBoolean("activa"), rs.getLong("version_objeto"));
    }

    private FormaPago forma(long id) {
        return jdbc.sql("SELECT * FROM forma_pago WHERE id = :id").param("id", id).query((rs, i) -> forma(rs)).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static Map<String, Object> datos(FormaPago f) {
        return Map.of("id", f.id(), "nombre", f.nombre(), "activa", f.activa());
    }

    public FormaPago crearFormaDePago(long admin, String nombre) {
        nombreObligatorio(nombre);
        try {
            return tx.execute(e -> {
                long id = jdbc.sql("INSERT INTO forma_pago (nombre) VALUES (:n) RETURNING id").param("n", nombre.trim()).query(Long.class).single();
                FormaPago f = forma(id);
                registro.registrar(admin, "FORMA_PAGO_CREADA", null, null, null, datos(f));
                emisor.catalogo(TiposEvento.FORMA_PAGO_CAMBIADA, f.versionObjeto(), datos(f));
                return f;
            });
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe una forma de pago con ese nombre.");
        }
    }

    /** Una forma usada no se borra: se inactiva. Al menos una forma debe quedar activa. */
    public FormaPago actualizarFormaDePago(long admin, long id, String nombre, Boolean activa) {
        try {
            return tx.execute(e -> {
                FormaPago antes = forma(id);
                String n = nombre == null ? antes.nombre() : nombre;
                boolean a = activa == null ? antes.activa() : activa;
                nombreObligatorio(n);
                if (antes.activa() && !a
                        && jdbc.sql("SELECT count(*) FROM forma_pago WHERE activa AND id <> :id").param("id", id).query(Long.class).single() == 0) {
                    throw new ErrorNegocio(CodigoError.CONFLICTO, "Debe quedar al menos una forma de pago activa.");
                }
                jdbc.sql("UPDATE forma_pago SET nombre = :n, activa = :a, version_objeto = version_objeto + 1 WHERE id = :id")
                        .param("n", n.trim()).param("a", a).param("id", id).update();
                FormaPago despues = forma(id);
                registro.registrar(admin, "FORMA_PAGO_CAMBIADA", null, null, datos(antes), datos(despues));
                emisor.catalogo(TiposEvento.FORMA_PAGO_CAMBIADA, despues.versionObjeto(), datos(despues));
                return despues;
            });
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe una forma de pago con ese nombre.");
        }
    }

    private static void nombreObligatorio(String nombre) {
        if (nombre == null || nombre.isBlank() || nombre.length() > 60) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Escribe un nombre de hasta 60 caracteres.");
        }
    }

    // ---------- Tipos de negocio ----------

    public List<TipoNegocio> tiposDeNegocio() {
        return jdbc.sql("SELECT id FROM tipo_negocio ORDER BY activo DESC, nombre").query(Long.class).list().stream().map(this::tipo).toList();
    }

    private TipoNegocio tipo(long id) {
        var f = jdbc.sql("SELECT * FROM tipo_negocio WHERE id = :id").param("id", id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        List<String> categorias = jdbc.sql("SELECT nombre FROM tipo_negocio_categoria WHERE tipo_negocio_id = :id ORDER BY nombre")
                .param("id", id).query(String.class).list();
        return new TipoNegocio(id, (String) f.get("nombre"), (Boolean) f.get("controla_lotes"), (Boolean) f.get("activo"), categorias,
                ((Number) f.get("version_objeto")).longValue());
    }

    private static Map<String, Object> datos(TipoNegocio t) {
        return Map.of("id", t.id(), "nombre", t.nombre(), "controlaLotes", t.controlaLotes(), "activo", t.activo(), "categorias", t.categorias());
    }

    public TipoNegocio crearTipoDeNegocio(long admin, String nombre, boolean controlaLotes, List<String> categorias) {
        nombreObligatorio(nombre);
        try {
            return tx.execute(e -> {
                long id = jdbc.sql("INSERT INTO tipo_negocio (nombre, controla_lotes) VALUES (:n, :l) RETURNING id")
                        .param("n", nombre.trim()).param("l", controlaLotes).query(Long.class).single();
                reemplazarCategorias(id, categorias);
                TipoNegocio t = tipo(id);
                registro.registrar(admin, "TIPO_NEGOCIO_CREADO", null, null, null, datos(t));
                emisor.catalogo(TiposEvento.TIPO_NEGOCIO_CAMBIADO, t.versionObjeto(), datos(t));
                return t;
            });
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe un tipo de negocio con ese nombre.");
        }
    }

    /** Los valores del tipo se aplican solo a productos nuevos de los negocios; no se tocan los existentes. */
    public TipoNegocio actualizarTipoDeNegocio(long admin, long id, String nombre, Boolean controlaLotes, Boolean activo, List<String> categorias) {
        try {
            return tx.execute(e -> {
                TipoNegocio antes = tipo(id);
                String n = nombre == null ? antes.nombre() : nombre;
                nombreObligatorio(n);
                jdbc.sql("UPDATE tipo_negocio SET nombre = :n, controla_lotes = :l, activo = :a, version_objeto = version_objeto + 1 WHERE id = :id")
                        .param("n", n.trim()).param("l", controlaLotes == null ? antes.controlaLotes() : controlaLotes)
                        .param("a", activo == null ? antes.activo() : activo).param("id", id).update();
                if (categorias != null) {
                    reemplazarCategorias(id, categorias);
                }
                TipoNegocio despues = tipo(id);
                registro.registrar(admin, "TIPO_NEGOCIO_CAMBIADO", null, null, datos(antes), datos(despues));
                emisor.catalogo(TiposEvento.TIPO_NEGOCIO_CAMBIADO, despues.versionObjeto(), datos(despues));
                return despues;
            });
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe un tipo de negocio con ese nombre.");
        }
    }

    private void reemplazarCategorias(long tipoId, List<String> categorias) {
        jdbc.sql("DELETE FROM tipo_negocio_categoria WHERE tipo_negocio_id = :id").param("id", tipoId).update();
        for (String c : new ArrayList<>(new java.util.LinkedHashSet<>(categorias == null ? List.of() : categorias))) {
            if (c != null && !c.isBlank()) {
                jdbc.sql("INSERT INTO tipo_negocio_categoria (tipo_negocio_id, nombre) VALUES (:id, :n) ON CONFLICT DO NOTHING")
                        .param("id", tipoId).param("n", c.trim()).update();
            }
        }
    }

    // ---------- Contacto de soporte ----------

    public Contacto contacto() {
        Map<String, String> m = new LinkedHashMap<>();
        jdbc.sql("SELECT clave, valor FROM parametro_plataforma WHERE clave LIKE 'soporte.%'").query().listOfRows()
                .forEach(f -> m.put((String) f.get("clave"), (String) f.get("valor")));
        return new Contacto(m.getOrDefault("soporte.telefono", ""), m.getOrDefault("soporte.whatsapp", ""));
    }

    public Contacto actualizarContacto(long admin, String telefono, String whatsapp) {
        for (String numero : new String[] {telefono, whatsapp}) {
            if (numero != null && !numero.isBlank() && !numero.trim().matches("\\+?\\d{7,15}")) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "Escribe solo números, con + al inicio si es internacional (7 a 15 dígitos).");
            }
        }
        return tx.execute(e -> {
            Contacto antes = contacto();
            Contacto despues = new Contacto(telefono == null ? "" : telefono.trim(), whatsapp == null ? "" : whatsapp.trim());
            jdbc.sql("UPDATE parametro_plataforma SET valor = :v, version_objeto = version_objeto + 1 WHERE clave = 'soporte.telefono'")
                    .param("v", despues.telefono()).update();
            jdbc.sql("UPDATE parametro_plataforma SET valor = :v, version_objeto = version_objeto + 1 WHERE clave = 'soporte.whatsapp'")
                    .param("v", despues.whatsapp()).update();
            registro.registrar(admin, "CONTACTO_SOPORTE_CAMBIADO", null, null, antes, despues);
            return despues;
        });
    }
}
