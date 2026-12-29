package ec.stockapp.inventarioventas.catalogo;

import static ec.stockapp.inventarioventas.comun.Contexto.texto;

import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Categorías de un solo nivel (RF-15) y unidades de medida (RF-16): se desactivan, no se borran. */
@Service
public class ServicioClasificaciones {

    public record Categoria(long id, String nombre, boolean activa) {
    }

    public record Unidad(long id, String nombre, String abreviatura, boolean esComun, boolean activa) {
    }

    private final JdbcClient jdbc;
    private final Emisor emisor;

    public ServicioClasificaciones(JdbcClient jdbc, Emisor emisor) {
        this.jdbc = jdbc;
        this.emisor = emisor;
    }

    // ---------- Categorías ----------

    @Transactional(readOnly = true)
    public List<Categoria> categorias(long negocioId, boolean soloActivas) {
        return jdbc.sql("SELECT id, nombre, activa FROM categoria WHERE negocio_id = :n " + (soloActivas ? "AND activa " : "") + "ORDER BY lower(nombre)")
                .param("n", negocioId).query((rs, i) -> new Categoria(rs.getLong("id"), rs.getString("nombre"), rs.getBoolean("activa"))).list();
    }

    @Transactional
    public Categoria crearCategoria(long negocioId, long actor, String nombre) {
        String n = texto(nombre, "El nombre", 80);
        try {
            long id = jdbc.sql("INSERT INTO categoria (negocio_id, nombre) VALUES (:n, :nombre) RETURNING id")
                    .param("n", negocioId).param("nombre", n).query(Long.class).single();
            emisor.accion(negocioId, actor, "CATEGORIA_CREADA", Map.of("categoriaId", id, "nombre", n));
            return new Categoria(id, n, true);
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya tienes una categoría con ese nombre.");
        }
    }

    @Transactional
    public Categoria renombrarCategoria(long negocioId, long actor, long id, String nombre) {
        Categoria antes = categoria(negocioId, id);
        String n = texto(nombre, "El nombre", 80);
        try {
            jdbc.sql("UPDATE categoria SET nombre = :nombre WHERE negocio_id = :n AND id = :id").param("nombre", n).param("n", negocioId).param("id", id).update();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya tienes una categoría con ese nombre.");
        }
        emisor.accion(negocioId, actor, "CATEGORIA_EDITADA", Map.of("categoriaId", id, "nombreAnterior", antes.nombre(), "nombreNuevo", n));
        return new Categoria(id, n, antes.activa());
    }

    @Transactional
    public Categoria activarCategoria(long negocioId, long actor, long id, boolean activa) {
        Categoria c = categoria(negocioId, id);
        if (c.activa() != activa) {
            jdbc.sql("UPDATE categoria SET activa = :a WHERE negocio_id = :n AND id = :id").param("a", activa).param("n", negocioId).param("id", id).update();
            emisor.accion(negocioId, actor, activa ? "CATEGORIA_ACTIVADA" : "CATEGORIA_DESACTIVADA", Map.of("categoriaId", id));
        }
        return new Categoria(id, c.nombre(), activa);
    }

    private Categoria categoria(long negocioId, long id) {
        return jdbc.sql("SELECT id, nombre, activa FROM categoria WHERE negocio_id = :n AND id = :id").param("n", negocioId).param("id", id)
                .query((rs, i) -> new Categoria(rs.getLong("id"), rs.getString("nombre"), rs.getBoolean("activa"))).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
    }

    // ---------- Unidades ----------

    @Transactional(readOnly = true)
    public List<Unidad> unidades(long negocioId, boolean soloActivas) {
        return jdbc.sql("SELECT id, nombre, abreviatura, es_comun, activa FROM unidad WHERE negocio_id = :n " + (soloActivas ? "AND activa " : "") + "ORDER BY es_comun DESC, lower(nombre)")
                .param("n", negocioId).query(ServicioClasificaciones::unidad).list();
    }

    private static Unidad unidad(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Unidad(rs.getLong("id"), rs.getString("nombre"), rs.getString("abreviatura"), rs.getBoolean("es_comun"), rs.getBoolean("activa"));
    }

    @Transactional
    public Unidad crearUnidad(long negocioId, long actor, String nombre, String abreviatura) {
        String n = texto(nombre, "El nombre", 40);
        String a = texto(abreviatura, "La abreviatura", 10);
        try {
            long id = jdbc.sql("INSERT INTO unidad (negocio_id, nombre, abreviatura) VALUES (:n, :nombre, :a) RETURNING id")
                    .param("n", negocioId).param("nombre", n).param("a", a).query(Long.class).single();
            emisor.accion(negocioId, actor, "UNIDAD_CREADA", Map.of("unidadId", id, "nombre", n));
            return new Unidad(id, n, a, false, true);
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe una unidad con ese nombre o esa abreviatura.");
        }
    }

    @Transactional
    public Unidad activarUnidad(long negocioId, long actor, long id, boolean activa) {
        Unidad u = jdbc.sql("SELECT id, nombre, abreviatura, es_comun, activa FROM unidad WHERE negocio_id = :n AND id = :id").param("n", negocioId)
                .param("id", id).query(ServicioClasificaciones::unidad).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        if (u.activa() != activa) {
            jdbc.sql("UPDATE unidad SET activa = :a WHERE negocio_id = :n AND id = :id").param("a", activa).param("n", negocioId).param("id", id).update();
            emisor.accion(negocioId, actor, activa ? "UNIDAD_ACTIVADA" : "UNIDAD_DESACTIVADA", Map.of("unidadId", id));
        }
        return new Unidad(id, u.nombre(), u.abreviatura(), u.esComun(), activa);
    }
}
