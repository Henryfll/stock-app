package ec.stockapp.auditorianotificaciones.correo;

import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Plantillas de correo en texto plano (sin HTML: no hay nada que inyectar). Cada plantilla declara los datos que
 * necesita; si falta alguno, el correo no se envía a medias.
 */
@Component
public class Plantillas {

    public record Mensaje(String asunto, String cuerpo) {
    }

    private record Plantilla(String asunto, String cuerpo, String... requeridos) {
    }

    private static final Map<String, Plantilla> TODAS = Map.of(
            "recuperar-acceso", new Plantilla("Recupera el acceso a tu cuenta",
                    "Recibimos una solicitud para recuperar el acceso a tu cuenta.\n\nUsa este enlace (vale {vigenciaMinutos} minutos y solo sirve una vez):\n{enlace}\n\nSi no fuiste tú, ignora este correo: tu contraseña no cambia.",
                    "enlace", "vigenciaMinutos"),
            "cuenta-bloqueada", new Plantilla("Una cuenta de tu negocio fue bloqueada",
                    "La cuenta {cuentaBloqueada} se bloqueó {minutos} minutos por varios intentos fallidos de ingreso.\n\nSi no fue alguien de tu equipo, considera restablecer su contraseña.",
                    "cuentaBloqueada", "minutos"),
            "correo-cambiado", new Plantilla("Cambiaron el correo de tu cuenta",
                    "El correo de tu cuenta ahora es {correoNuevo}. Este correo ya no recibirá avisos.\n\nSi no esperabas este cambio, comunícate con el dueño de tu negocio.",
                    "correoNuevo"),
            "dueno-nombrado", new Plantilla("Hay un nuevo dueño en tu negocio",
                    "{cuenta} ahora es dueño de tu negocio.", "cuenta"),
            "dueno-quitado", new Plantilla("Un dueño dejó de serlo en tu negocio",
                    "{cuenta} ya no es dueño de tu negocio.", "cuenta"),
            "datos-negocio-corregidos", new Plantilla("El soporte corrigió los datos de tu negocio",
                    "Tras verificar los documentos, el soporte de la plataforma corrigió los datos de tu negocio. RUC: {ruc}. Razón social: {razonSocial}. Si no lo esperabas, comunícate con el soporte.",
                    "ruc", "razonSocial"),
            "tarifa-iva-reemplazada", new Plantilla("Cambió una tarifa de IVA en tus productos",
                    "La tarifa «{anterior}» fue reemplazada por «{nueva}». Tus productos que la usaban pasan a la nueva tarifa para las ventas nuevas; las ventas ya registradas no cambian.",
                    "anterior", "nueva"),
            "acceso-recuperado-soporte", new Plantilla("El soporte restableció el acceso de un dueño de tu negocio",
                    "Tras verificar su identidad, el soporte de la plataforma restableció el acceso de {cuenta}. Si no lo esperabas, comunícate con el soporte.", "cuenta"),
            "dueno-reemplazado", new Plantilla("El soporte reemplazó a un dueño de tu negocio",
                    "El soporte de la plataforma, tras verificar los documentos, cambió a un dueño de tu negocio: ahora es {cuenta}. Si no lo esperabas, comunícate con el soporte.", "cuenta"));

    public Optional<Mensaje> generar(String plantilla, Map<String, Object> datos) {
        Plantilla p = TODAS.get(plantilla);
        if (p == null) {
            return Optional.empty();
        }
        for (String requerido : p.requeridos()) {
            if (datos == null || datos.get(requerido) == null) {
                return Optional.empty();
            }
        }
        String cuerpo = p.cuerpo();
        for (Map.Entry<String, Object> e : datos.entrySet()) {
            cuerpo = cuerpo.replace("{" + e.getKey() + "}", limpiar(String.valueOf(e.getValue())));
        }
        return Optional.of(new Mensaje(p.asunto(), cuerpo));
    }

    /** Los datos vienen de otros servicios: se quitan saltos de línea para que no puedan fabricar párrafos falsos. */
    private static String limpiar(String texto) {
        return texto.replace("\r", " ").replace("\n", " ");
    }
}
