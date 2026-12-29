package ec.stockapp.inventarioventas.local;

import static ec.stockapp.inventarioventas.comun.Contexto.opcional;
import static ec.stockapp.inventarioventas.comun.Contexto.texto;

import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.inventarioventas.stock.Existencias;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.ContextoActual;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Locales del negocio (RF-01, BE-30): se desactivan, nunca se borran, y solo con el stock en cero (regla 16). */
@Service
public class ServicioLocales {

    public record Local(long id, String nombre, String direccion, String telefono, String codigoSri, boolean activo, long version) {
    }

    private final JdbcClient jdbc;
    private final Emisor emisor;
    private final Existencias existencias;

    public ServicioLocales(JdbcClient jdbc, Emisor emisor, Existencias existencias) {
        this.jdbc = jdbc;
        this.emisor = emisor;
        this.existencias = existencias;
    }

    private static Local mapear(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Local(rs.getLong("id"), rs.getString("nombre"), rs.getString("direccion"), rs.getString("telefono"),
                rs.getString("codigo_sri"), rs.getBoolean("activo"), rs.getLong("version_objeto"));
    }

    /** El dueño y quien administra locales ven todos; el resto, solo los locales que tiene asignados. */
    @Transactional(readOnly = true)
    public List<Local> listar(long negocioId, boolean verTodos, boolean soloActivos) {
        var ctx = ContextoActual.requerido();
        return jdbc.sql("SELECT * FROM local WHERE negocio_id = :n " + (soloActivos ? "AND activo " : "") + "ORDER BY lower(nombre)")
                .param("n", negocioId).query(ServicioLocales::mapear).list().stream()
                .filter(l -> verTodos || ctx.puedeOperarEnLocal(l.id())).toList();
    }

    @Transactional(readOnly = true)
    public Local obtener(long negocioId, long id) {
        return jdbc.sql("SELECT * FROM local WHERE negocio_id = :n AND id = :id").param("n", negocioId).param("id", id)
                .query(ServicioLocales::mapear).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
    }

    @Transactional
    public Local crear(long negocioId, long actor, String nombre, String direccion, String telefono, String codigoSri) {
        Local nuevo = validar(nombre, direccion, telefono, codigoSri);
        try {
            long id = jdbc.sql("""
                    INSERT INTO local (negocio_id, nombre, direccion, telefono, codigo_sri) VALUES (:n, :nombre, :dir, :tel, :sri) RETURNING id
                    """).param("n", negocioId).param("nombre", nuevo.nombre()).param("dir", nuevo.direccion()).param("tel", nuevo.telefono())
                    .param("sri", nuevo.codigoSri()).query(Long.class).single();
            emisor.local(TiposEvento.LOCAL_CREADO, negocioId, id, true, 1);
            emisor.accion(negocioId, actor, "LOCAL_CREADO", Map.of("localId", id, "nombre", nuevo.nombre()));
            return obtener(negocioId, id);
        } catch (DuplicateKeyException e) {
            throw nombreRepetido();
        }
    }

    @Transactional
    public Local editar(long negocioId, long actor, long id, String nombre, String direccion, String telefono, String codigoSri) {
        Local antes = bloquear(negocioId, id);
        Local nuevo = validar(nombre, direccion, telefono, codigoSri);
        try {
            jdbc.sql("""
                    UPDATE local SET nombre = :nombre, direccion = :dir, telefono = :tel, codigo_sri = :sri, version_objeto = version_objeto + 1
                    WHERE negocio_id = :n AND id = :id
                    """).param("nombre", nuevo.nombre()).param("dir", nuevo.direccion()).param("tel", nuevo.telefono())
                    .param("sri", nuevo.codigoSri()).param("n", negocioId).param("id", id).update();
        } catch (DuplicateKeyException e) {
            throw nombreRepetido();
        }
        Local despues = obtener(negocioId, id);
        emisor.local(TiposEvento.LOCAL_ACTUALIZADO, negocioId, id, despues.activo(), despues.version());
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("localId", id);
        if (!antes.nombre().equals(despues.nombre())) {
            detalle.put("nombreAnterior", antes.nombre());
            detalle.put("nombreNuevo", despues.nombre());
        }
        emisor.accion(negocioId, actor, "LOCAL_EDITADO", detalle);
        return despues;
    }

    @Transactional
    public Local desactivar(long negocioId, long actor, long id) {
        Local l = bloquear(negocioId, id);
        if (!l.activo()) {
            return l;
        }
        if (existencias.hayEnLocal(negocioId, id)) {
            throw new ErrorNegocio(CodigoError.CONFLICTO,
                    "El local aún tiene stock. Déjalo en cero con una transferencia, una baja o un conteo antes de desactivarlo.");
        }
        return cambiarActivo(negocioId, actor, id, false, TiposEvento.LOCAL_DESACTIVADO, "LOCAL_DESACTIVADO");
    }

    @Transactional
    public Local reactivar(long negocioId, long actor, long id) {
        Local l = bloquear(negocioId, id);
        return l.activo() ? l : cambiarActivo(negocioId, actor, id, true, TiposEvento.LOCAL_ACTUALIZADO, "LOCAL_REACTIVADO");
    }

    private Local cambiarActivo(long negocioId, long actor, long id, boolean activo, String tipoEvento, String accion) {
        jdbc.sql("UPDATE local SET activo = :a, version_objeto = version_objeto + 1 WHERE negocio_id = :n AND id = :id")
                .param("a", activo).param("n", negocioId).param("id", id).update();
        Local l = obtener(negocioId, id);
        emisor.local(tipoEvento, negocioId, id, activo, l.version());
        emisor.accion(negocioId, actor, accion, Map.of("localId", id));
        return l;
    }

    private Local bloquear(long negocioId, long id) {
        return jdbc.sql("SELECT * FROM local WHERE negocio_id = :n AND id = :id FOR UPDATE").param("n", negocioId).param("id", id)
                .query(ServicioLocales::mapear).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static Local validar(String nombre, String direccion, String telefono, String codigoSri) {
        String sri = opcional(codigoSri, "El código del SRI", 3);
        if (sri != null && !sri.matches("\\d{3}")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El código de establecimiento del SRI tiene 3 dígitos, por ejemplo 001.");
        }
        return new Local(0, texto(nombre, "El nombre", 120), opcional(direccion, "La dirección", 250), opcional(telefono, "El teléfono", 30), sri, true, 1);
    }

    private static ErrorNegocio nombreRepetido() {
        return new ErrorNegocio(CodigoError.CONFLICTO, "Ya tienes un local con ese nombre.");
    }
}
