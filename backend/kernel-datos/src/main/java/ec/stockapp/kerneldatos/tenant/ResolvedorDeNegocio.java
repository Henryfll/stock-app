package ec.stockapp.kerneldatos.tenant;

import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import java.util.Map;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;

/**
 * Entrega a Hibernate el negocio de la petición. Sin contexto, o con un administrador (que no tiene negocio),
 * devuelve {@link #SIN_NEGOCIO}: ninguna fila tiene ese valor, así que las lecturas no devuelven nada y toda
 * tabla de negocio debe llevar {@code CHECK (negocio_id > 0)}, con lo que una escritura también se rechaza.
 * Esto permite abrir transacciones en procesos sin negocio (relevo de eventos, eventos globales) sin abrir un hueco.
 * Solo cubre el acceso por JPA; las consultas SQL propias deben recibir el negocio como primer parámetro.
 */
public class ResolvedorDeNegocio implements CurrentTenantIdentifierResolver<Long>, HibernatePropertiesCustomizer {

    public static final long SIN_NEGOCIO = -1L;

    @Override
    public Long resolveCurrentTenantIdentifier() {
        return ContextoActual.actual()
                .map(ContextoUsuario::negocioId)
                .orElse(SIN_NEGOCIO);
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return false;
    }

    @Override
    public void customize(Map<String, Object> propiedades) {
        propiedades.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, this);
    }
}
