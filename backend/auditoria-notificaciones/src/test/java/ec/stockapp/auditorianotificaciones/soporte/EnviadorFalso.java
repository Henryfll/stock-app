package ec.stockapp.auditorianotificaciones.soporte;

import ec.stockapp.auditorianotificaciones.correo.EnviadorCorreo;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

public class EnviadorFalso implements EnviadorCorreo {

    public record Enviado(String destinatario, String asunto, String cuerpo) {
    }

    public final List<Enviado> enviados = new CopyOnWriteArrayList<>();
    public final AtomicBoolean fallar = new AtomicBoolean(false);

    @Override
    public void enviar(String destinatario, String asunto, String cuerpo) {
        if (fallar.get()) {
            throw new IllegalStateException("proveedor caído");
        }
        enviados.add(new Enviado(destinatario, asunto, cuerpo));
    }
}
