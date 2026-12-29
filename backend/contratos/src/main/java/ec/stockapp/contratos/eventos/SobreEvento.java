package ec.stockapp.contratos.eventos;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Sobre común de todos los eventos entre servicios. La entrega es al menos una vez, así que los consumidores
 * deben ser idempotentes por {@code id}; los eventos que cambian el estado de un objeto llevan
 * {@code versionObjeto} para descartar los que llegan desordenados.
 *
 * @param datos contenido del evento como JSON, definido por el contrato de cada {@code tipo}
 */
public record SobreEvento(
        UUID id,
        String tipo,
        int versionEsquema,
        Long negocioId,
        Instant ocurridoEn,
        long versionObjeto,
        String datos) {

    public SobreEvento {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(ocurridoEn, "ocurridoEn");
        Objects.requireNonNull(datos, "datos");
    }

    public static SobreEvento nuevo(String tipo, Long negocioId, Instant ocurridoEn, long versionObjeto, String datosJson) {
        return new SobreEvento(UUID.randomUUID(), tipo, 1, negocioId, ocurridoEn, versionObjeto, datosJson);
    }
}
