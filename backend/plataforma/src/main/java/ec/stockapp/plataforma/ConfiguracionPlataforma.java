package ec.stockapp.plataforma;

import ec.stockapp.kernel.seguridad.ClavesToken;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import ec.stockapp.kerneldatos.almacen.AlmacenLocal;
import ec.stockapp.kerneldatos.almacen.AlmacenObjetos;
import ec.stockapp.plataforma.integracion.ClienteExportacion;
import ec.stockapp.plataforma.integracion.ClienteExportacionHttp;
import ec.stockapp.plataforma.integracion.ClienteIdentidad;
import ec.stockapp.plataforma.integracion.ClienteIdentidadHttp;
import ec.stockapp.plataforma.integracion.ClienteInventario;
import ec.stockapp.plataforma.integracion.ClienteInventarioHttp;
import ec.stockapp.plataforma.integracion.SinInventario;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Configuration
class ConfiguracionPlataforma {

    @Bean
    @ConditionalOnMissingBean
    TransactionTemplate plantillaTransaccional(PlatformTransactionManager gestor) {
        return new TransactionTemplate(gestor);
    }

    /** Plataforma firma sus llamadas con su propia clave; identidad tiene registrada la pública (claves-servicio.plataforma). */
    @Bean
    @ConditionalOnMissingBean
    ClienteIdentidad clienteIdentidad(@Value("${stockapp.integracion.identidad-url}") String url,
            @Value("${stockapp.integracion.clave-privada:}") String clavePrivada, Clock reloj) {
        if (!StringUtils.hasText(clavePrivada)) {
            throw new IllegalStateException("Falta stockapp.integracion.clave-privada (PEM de la clave con la que plataforma firma sus llamadas)");
        }
        return new ClienteIdentidadHttp(url, new EmisorTokenServicio("plataforma", ClavesToken.leerPrivada(clavePrivada), reloj, Duration.ofMinutes(2)));
    }

    /** Con {@code stockapp.integracion.inventario-url} el paso 3 del alta crea el primer local; sin ella, se omite. */
    @Bean
    @ConditionalOnMissingBean
    ClienteInventario clienteInventario(@Value("${stockapp.integracion.inventario-url:}") String url,
            @Value("${stockapp.integracion.clave-privada:}") String clavePrivada, Clock reloj) {
        if (!StringUtils.hasText(url)) {
            return new SinInventario();
        }
        return new ClienteInventarioHttp(url, new EmisorTokenServicio("plataforma", ClavesToken.leerPrivada(clavePrivada), reloj, Duration.ofMinutes(2)));
    }

    /** Descarga de datos: pide su parte a identidad y a inventario con la misma clave de servicio de plataforma. */
    @Bean
    @ConditionalOnMissingBean
    ClienteExportacion clienteExportacion(@Value("${stockapp.integracion.identidad-url}") String identidadUrl,
            @Value("${stockapp.integracion.inventario-url:}") String inventarioUrl, @Value("${stockapp.integracion.clave-privada:}") String clavePrivada, Clock reloj) {
        if (!StringUtils.hasText(clavePrivada) || !StringUtils.hasText(inventarioUrl)) {
            return (servicio, negocioId) -> {
                throw new ec.stockapp.kernel.errores.ErrorNegocio(ec.stockapp.kernel.errores.CodigoError.SERVICIO_NO_DISPONIBLE);
            };
        }
        return new ClienteExportacionHttp(identidadUrl, inventarioUrl, new EmisorTokenServicio("plataforma", ClavesToken.leerPrivada(clavePrivada), reloj, Duration.ofMinutes(2)));
    }

    /** Sistema de archivos hasta que haya credenciales de S3 (§9.3): la interfaz es la misma. */
    @Bean
    @ConditionalOnMissingBean
    AlmacenObjetos almacenObjetos(@Value("${stockapp.exportaciones.directorio}") String directorio, @Value("${stockapp.almacen.s3.bucket:}") String bucket,
            @Value("${stockapp.almacen.s3.region:us-east-1}") String region, @Value("${stockapp.almacen.s3.endpoint:}") String endpoint,
            @Value("${stockapp.almacen.s3.access-key:}") String accessKey, @Value("${stockapp.almacen.s3.secret-key:}") String secretKey) {
        return ec.stockapp.kerneldatos.almacen.Almacenes.crear(bucket, region, endpoint, accessKey, secretKey, "exportaciones", directorio);
    }

    /** Un solo hilo: las exportaciones son pesadas y raras; pedir otra mientras corre una devuelve la misma. */
    @Bean(name = "ejecutorExportaciones")
    @ConditionalOnMissingBean(name = "ejecutorExportaciones")
    java.util.concurrent.Executor ejecutorExportaciones() {
        var e = new org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor();
        e.setCorePoolSize(1);
        e.setMaxPoolSize(1);
        e.setQueueCapacity(20);
        e.setThreadNamePrefix("exportacion-");
        e.initialize();
        return e;
    }
}
