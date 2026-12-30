package ec.stockapp.plataforma.soporte;

import ec.stockapp.plataforma.integracion.ClienteIdentidad;
import ec.stockapp.plataforma.integracion.ClienteInventario;
import ec.stockapp.plataforma.integracion.ClienteExportacion;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
public class ConfiguracionDePrueba {

    public static class InventarioFalso implements ClienteInventario {
        public boolean disponible;
        public boolean falla;
        public int creados;
        public ImpactoTarifa impacto = new ImpactoTarifa(0, 0, java.util.List.of());

        @Override
        public ImpactoTarifa impactoDeTarifa(long tarifaId) {
            if (falla) {
                throw new ec.stockapp.kernel.errores.ErrorNegocio(ec.stockapp.kernel.errores.CodigoError.SERVICIO_NO_DISPONIBLE);
            }
            return impacto;
        }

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

    /** Cada parte es un ZIP con un CSV, como lo devuelven identidad e inventario. */
    public static class ExportacionFalsa implements ClienteExportacion {
        public boolean falla;
        public String archivoMalo;
        public final java.util.List<String> llamadas = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public byte[] parte(String servicio, long negocioId) {
            llamadas.add(servicio + ":" + negocioId);
            if (falla) {
                throw new IllegalStateException(servicio + " caído");
            }
            try (var salida = new ByteArrayOutputStream(); var zip = new ZipOutputStream(salida, StandardCharsets.UTF_8)) {
                zip.putNextEntry(new ZipEntry(archivoMalo != null ? archivoMalo : servicio + "_datos.csv"));
                zip.write(("negocio\r\n" + negocioId + "\r\n").getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                zip.finish();
                return salida.toByteArray();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }

    @Bean
    @Primary
    ExportacionFalsa exportacionFalsa() {
        return new ExportacionFalsa();
    }

    /** Las exportaciones corren en el mismo hilo para que las pruebas sean deterministas. */
    @Bean(name = "ejecutorExportaciones")
    Executor ejecutorExportaciones() {
        return Runnable::run;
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
