package ec.stockapp.inventarioventas.alta;

import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Paso 3 del alta de un negocio (RF-41): deja listo el catálogo inicial, con las unidades comunes, las categorías
 * sugeridas del tipo de negocio y el primer local. Es idempotente por {@code altaId}: plataforma puede repetir la llamada.
 */
@Service
public class ServicioAltas {

    public record Alta(UUID altaId, long negocioId, String nombreLocal, boolean controlaLotes, List<String> categorias) {
    }

    public record Resultado(long localId, boolean yaExistia) {
    }

    private static final List<String[]> UNIDADES_COMUNES = List.of(new String[] {"Unidad", "u"}, new String[] {"Kilogramo", "kg"},
            new String[] {"Libra", "lb"}, new String[] {"Litro", "l"}, new String[] {"Caja", "caja"}, new String[] {"Docena", "doc"},
            new String[] {"Metro", "m"});

    private final JdbcClient jdbc;
    private final Emisor emisor;

    public ServicioAltas(JdbcClient jdbc, Emisor emisor) {
        this.jdbc = jdbc;
        this.emisor = emisor;
    }

    @Transactional
    public Resultado crear(Alta a) {
        if (a.negocioId() <= 0 || a.altaId() == null || a.nombreLocal() == null || a.nombreLocal().isBlank()) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El alta necesita altaId, negocioId y el nombre del local.");
        }
        int nuevo;
        try {
            nuevo = jdbc.sql("INSERT INTO negocio_config (negocio_id, alta_id, controla_lotes_inicial) VALUES (:n, :a, :l) ON CONFLICT (negocio_id) DO NOTHING")
                    .param("n", a.negocioId()).param("a", a.altaId()).param("l", a.controlaLotes()).update();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Esa alta ya se usó para otro negocio.");
        }
        if (nuevo == 0) {
            UUID existente = jdbc.sql("SELECT alta_id FROM negocio_config WHERE negocio_id = :n").param("n", a.negocioId()).query(UUID.class).single();
            if (!existente.equals(a.altaId())) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "El negocio ya tiene su catálogo inicial de otra alta.");
            }
            long local = jdbc.sql("SELECT min(id) FROM local WHERE negocio_id = :n").param("n", a.negocioId()).query(Long.class).single();
            return new Resultado(local, true);
        }
        for (String[] u : UNIDADES_COMUNES) {
            jdbc.sql("INSERT INTO unidad (negocio_id, nombre, abreviatura, es_comun) VALUES (:n, :nombre, :abr, true)")
                    .param("n", a.negocioId()).param("nombre", u[0]).param("abr", u[1]).update();
        }
        var vistas = new LinkedHashSet<String>();
        for (String c : a.categorias() == null ? List.<String>of() : a.categorias()) {
            if (c != null && !c.isBlank() && vistas.add(c.trim().toLowerCase(java.util.Locale.ROOT))) {
                jdbc.sql("INSERT INTO categoria (negocio_id, nombre) VALUES (:n, :nombre)").param("n", a.negocioId()).param("nombre", c.trim()).update();
            }
        }
        long local = jdbc.sql("INSERT INTO local (negocio_id, nombre) VALUES (:n, :nombre) RETURNING id").param("n", a.negocioId())
                .param("nombre", a.nombreLocal().trim()).query(Long.class).single();
        emisor.local(TiposEvento.LOCAL_CREADO, a.negocioId(), local, true, 1);
        return new Resultado(local, false);
    }
}
