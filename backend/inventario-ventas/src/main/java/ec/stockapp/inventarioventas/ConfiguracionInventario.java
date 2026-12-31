package ec.stockapp.inventarioventas;

import ec.stockapp.kerneldatos.almacen.AlmacenObjetos;
import ec.stockapp.kerneldatos.almacen.Almacenes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ConfiguracionInventario {

    /** Fotos de productos: S3 si hay bucket configurado ({@code STOCKAPP_ALMACEN_S3_BUCKET}); si no, una carpeta local. */
    @Bean
    @ConditionalOnMissingBean
    AlmacenObjetos almacenDeFotos(@Value("${stockapp.fotos.directorio:./datos-fotos}") String directorio, @Value("${stockapp.almacen.s3.bucket:}") String bucket,
            @Value("${stockapp.almacen.s3.region:us-east-1}") String region, @Value("${stockapp.almacen.s3.endpoint:}") String endpoint,
            @Value("${stockapp.almacen.s3.access-key:}") String accessKey, @Value("${stockapp.almacen.s3.secret-key:}") String secretKey) {
        return Almacenes.crear(bucket, region, endpoint, accessKey, secretKey, "", directorio);
    }
}
