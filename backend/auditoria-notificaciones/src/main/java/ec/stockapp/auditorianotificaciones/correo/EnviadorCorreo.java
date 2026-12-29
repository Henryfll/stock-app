package ec.stockapp.auditorianotificaciones.correo;

/** Puerto de salida del correo: SMTP (Mailpit, SES) en producción y desarrollo; un doble en las pruebas. */
public interface EnviadorCorreo {

    /** Lanza una excepción si no pudo entregar el correo al proveedor. */
    void enviar(String destinatario, String asunto, String cuerpo);
}
