package ec.stockapp.identidadacceso.web;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.identidadacceso.cuenta.ServicioAutenticacion;
import ec.stockapp.identidadacceso.administradores.ServicioAdministradores;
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

    public record LoginPeticion(@NotBlank String correo, @NotBlank String clave, @NotBlank String tipo, String codigo, String ip, String dispositivo) {
    }

    public record TokenPeticion(@NotBlank String token) {
    }

    public record ReautenticarPeticion(@NotBlank String token, @NotBlank String clave, String codigo, String ip) {
    }

    public record AdministradorPeticion(@NotBlank String correo, @NotBlank String nombre) {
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
    public record ExportacionPeticion(@Positive long negocioId) {
    }

    public record ReemplazoPeticion(@Positive long adminCuentaId, @Positive long negocioId, @Positive long membresiaId, @NotBlank String nombre, @NotBlank String correo, String telefono) {
    }

    public record RecuperacionPeticion2(@Positive long adminCuentaId, @Positive long negocioId, @Positive long membresiaId, String correoNuevo) {
    }

    private final ec.stockapp.identidadacceso.equipo.ServicioRecuperacionSoporte recuperacionSoporte;
    private final ec.stockapp.identidadacceso.equipo.ServicioReemplazoDueno reemplazoDueno;
    private final ServicioAlta alta;
    private final ServicioReferencias referencias;
    private final ServicioAdministradores administradores;
    private final ec.stockapp.identidadacceso.exportacion.ServicioExportacion exportacion;

    public ControladorInterno(ServicioAutenticacion autenticacion, ServicioSesiones sesiones, ServicioAlta alta,
            ServicioReferencias referencias, ServicioAdministradores administradores, ec.stockapp.identidadacceso.exportacion.ServicioExportacion exportacion,
            ec.stockapp.identidadacceso.equipo.ServicioReemplazoDueno reemplazoDueno,
            ec.stockapp.identidadacceso.equipo.ServicioRecuperacionSoporte recuperacionSoporte) {
        this.recuperacionSoporte = recuperacionSoporte;
        this.reemplazoDueno = reemplazoDueno;
        this.exportacion = exportacion;
        this.autenticacion = autenticacion;
        this.sesiones = sesiones;
        this.alta = alta;
        this.referencias = referencias;
        this.administradores = administradores;
    }

    @PostMapping("/auth/login")
    public ServicioAutenticacion.ResultadoLogin login(@Valid @RequestBody LoginPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "login");
        return autenticacion.iniciarSesion(p.correo(), p.clave(), p.codigo(), p.tipo(), p.ip(), p.dispositivo());
    }

    @PostMapping("/sesiones/introspeccion")
    public Introspeccion introspeccion(@Valid @RequestBody TokenPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "introspeccion");
        return sesiones.introspeccionar(p.token());
    }

    /** Confirma de nuevo la identidad del administrador de la sesión; devuelve hasta cuándo vale (segundos desde 1970). */
    @PostMapping("/sesiones/reautenticar")
    public java.util.Map<String, Object> reautenticar(@Valid @RequestBody ReautenticarPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "reautenticar");
        Introspeccion i = sesiones.introspeccionar(p.token());
        long hasta = autenticacion.reautenticar(i.cuentaId(), i.sesionId(), p.clave(), p.codigo(), p.ip());
        return java.util.Map.of("reautenticadaHasta", hasta);
    }

    /** Alta de un administrador por script (sin pantalla de registro): la contraseña temporal y el enlace TOTP salen una sola vez. */
    @PostMapping("/administradores")
    public ServicioAdministradores.AdministradorNuevo crearAdministrador(@Valid @RequestBody AdministradorPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "administradores");
        return administradores.crear(p.correo(), p.nombre());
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

    /** Parte de identidad de la exportación del negocio (RF-45): un ZIP con un CSV por entidad. */
    @PostMapping(value = "/exportacion", produces = "application/zip")
    public byte[] exportar(@RequestBody @Valid ExportacionPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "exportacion");
        return exportacion.generar(p.negocioId());
    }

    /** Dueños del negocio, para que soporte elija a cuál reemplazar. */
    @PostMapping("/duenos/listar")
    public java.util.List<ec.stockapp.identidadacceso.equipo.ServicioReemplazoDueno.Dueno> duenos(@RequestBody @Valid ExportacionPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "duenos");
        return reemplazoDueno.duenos(p.negocioId());
    }

    /** RF-57: la contraseña temporal sale una sola vez, en esta respuesta, hacia plataforma. */
    @PostMapping("/duenos/reemplazo")
    public ec.stockapp.identidadacceso.equipo.ServicioReemplazoDueno.Reemplazo reemplazar(@RequestBody @Valid ReemplazoPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "duenos");
        return reemplazoDueno.reemplazar(p.adminCuentaId(), p.negocioId(), p.membresiaId(), p.nombre(), p.correo(), p.telefono());
    }

    @PostMapping("/miembros/listar")
    public java.util.List<ec.stockapp.identidadacceso.equipo.ServicioRecuperacionSoporte.Miembro> miembros(@RequestBody @Valid ExportacionPeticion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "duenos");
        return recuperacionSoporte.miembros(p.negocioId());
    }

    /** RF-47/60: la contraseña temporal sale una sola vez, en esta respuesta, hacia plataforma. */
    @PostMapping("/miembros/recuperacion")
    public ec.stockapp.identidadacceso.equipo.ServicioRecuperacionSoporte.Recuperacion recuperar(@RequestBody @Valid RecuperacionPeticion2 p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "duenos");
        return recuperacionSoporte.recuperar(p.adminCuentaId(), p.negocioId(), p.membresiaId(), p.correoNuevo());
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
