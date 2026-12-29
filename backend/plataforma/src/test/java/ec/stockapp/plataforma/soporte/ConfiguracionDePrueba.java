package ec.stockapp.plataforma.soporte;

import ec.stockapp.plataforma.integracion.ClienteIdentidad;
import ec.stockapp.plataforma.integracion.ClienteInventario;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
public class ConfiguracionDePrueba {

    public static class InventarioFalso implements ClienteInventario {
        public boolean disponible;
        public boolean falla;
        public int creados;

        @Override
        public boolean disponible() {
            return disponible;
        }

        @Override
        public void crearPrimerLocal(UUID altaId, long negocioId, String nombreLocal, boolean controlaLotes, java.util.List<String> categorias) {
            if (falla) {
                throw new IllegalStateException("inventario caído");
            }
            creados++;
        }
    }

    @Bean
    @Primary
    IdentidadFalsa identidadFalsa() {
        return new IdentidadFalsa();
    }

    @Bean
    @Primary
    InventarioFalso inventarioFalso() {
        return new InventarioFalso();
    }
}
