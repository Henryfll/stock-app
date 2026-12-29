package ec.stockapp.identidadacceso.web;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.identidadacceso.cuenta.ServicioAutenticacion;
import ec.stockapp.identidadacceso.equipo.ServicioAlta;
import ec.stockapp.identidadacceso.equipo.ServicioReferencias;
import ec.stockapp.identidadacceso.sesion.Introspeccion;
import ec.stockapp.identidadacceso.sesion.ServicioSesiones;
import ec.stockapp.kernelweb.FiltroTokenServicio;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Rutas {@code /internal/**}: solo las llama otro servicio con token de servicio y la operación permitida. */
@RestController
@RequestMapping("/internal")
public class ControladorInterno {

    public record LoginPeticion(@NotBlank String correo, @NotBlank String clave, @NotBlank String tipo, String ip, String dispositivo) {
    }

    public record TokenPeticion(@NotBlank String token) {
    }

    public record RecuperacionPeticion(@NotBlank String correo) {
    }

    public record RestablecerPeticion(@NotBlank String token, @NotBlank String claveNueva) {
    }

    public record AltaPeticion(@Positive long negocioId, @NotBlank String estado, @NotBlank String correo,
            @NotBlank String nombre, String telefono) {
    }

    private final ServicioAutenticacion autenticacion;
    private final ServicioSesiones sesiones;
    private final ServicioAlta alta;
    private final ServicioReferencias referencias;

    public ControladorInterno(ServicioAutenticacion autenticacion, ServicioSesiones sesiones, ServicioAlta alta,
            ServicioReferencias referencias) {
        this.autenticacion = autenticacion;
        this.sesiones = sesiones;
        this.alta = alta;
        this.referencias = referencias;
    }

    @PostMapping("/auth/login")
    public ServicioAutenticacion.ResultadoLogin login(@Valid @RequestBody LoginPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "login");
        return autenticacion.iniciarSesion(p.correo(), p.clave(), p.tipo(), p.ip(), p.dispositivo());
    }

    @PostMapping("/sesiones/introspeccion")
    public Introspeccion introspeccion(@Valid @RequestBody TokenPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "introspeccion");
        return sesiones.introspeccionar(p.token());
    }

    @PostMapping("/sesiones/cerrar")
    public void cerrar(@Valid @RequestBody TokenPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "cerrar-sesion");
        sesiones.cerrar(p.token());
    }

    @PostMapping("/auth/recuperacion/solicitar")
    public void solicitarRecuperacion(@Valid @RequestBody RecuperacionPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "recuperacion");
        autenticacion.solicitarRecuperacion(p.correo());
    }

    @PostMapping("/auth/recuperacion/restablecer")
    public void restablecer(@Valid @RequestBody RestablecerPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "recuperacion");
        autenticacion.restablecerConToken(p.token(), p.claveNueva());
    }

    @PostMapping("/altas")
    public ServicioAlta.ResultadoAlta alta(@Valid @RequestBody AltaPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "alta");
        return alta.crearNegocioConDueno(p.negocioId(), p.estado(), p.correo(), p.nombre(), p.telefono());
    }

    // Puente hasta que los eventos lleguen por RabbitMQ: la misma lógica idempotente que usará el consumidor.
    @PostMapping("/referencias/negocio")
    public void estadoNegocio(@RequestBody SobreEvento evento, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "referencias");
        referencias.aplicarEstadoNegocio(evento);
    }

    @PostMapping("/referencias/local")
    public void local(@RequestBody SobreEvento evento, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "referencias");
        referencias.aplicarLocal(evento);
    }
}
