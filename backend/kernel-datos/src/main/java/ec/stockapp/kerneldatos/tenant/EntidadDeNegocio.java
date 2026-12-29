package ec.stockapp.kerneldatos.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.TenantId;

/**
 * Base de toda entidad que pertenece a un negocio. Hibernate llena {@code negocio_id} al insertar y agrega
 * {@code negocio_id = ?} a cada consulta, tomando el valor del contexto de la petición. Un servicio no puede
 * consultar por JPA sin un negocio en el contexto.
 */
@MappedSuperclass
public abstract class EntidadDeNegocio {

    @TenantId
    @Column(name = "negocio_id", nullable = false, updatable = false)
    private Long negocioId;

    public Long getNegocioId() {
        return negocioId;
    }
}
