package ec.stockapp.plataforma.soporte;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.plataforma.integracion.ClienteIdentidad;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Identidad simulada: recuerda qué correos tienen cuenta y qué estados confirmó, y puede "caerse". */
public class IdentidadFalsa implements ClienteIdentidad {

    public final AtomicBoolean caida = new AtomicBoolean(false);
    /** Solo la confirmación de estado falla (la cuenta del dueño sí se crea). */
    public final AtomicBoolean confirmacionCaida = new AtomicBoolean(false);
    public final Set<String> correosConCuenta = new HashSet<>();
    public final Set<Long> negociosCreados = new HashSet<>();
    public final List<SobreEvento> estadosConfirmados = new ArrayList<>();
    public int llamadasDeAlta;
    public final List<DuenoActual> duenos = new ArrayList<>();
    public final List<String> reemplazos = new ArrayList<>();
    public final List<MiembroActual> miembros = new ArrayList<>();
    public final List<String> recuperaciones = new ArrayList<>();

    public void reiniciar() {
        caida.set(false);
        confirmacionCaida.set(false);
        correosConCuenta.clear();
        negociosCreados.clear();
        estadosConfirmados.clear();
        llamadasDeAlta = 0;
        duenos.clear();
        reemplazos.clear();
        miembros.clear();
        recuperaciones.clear();
    }

    @Override
    public synchronized Dueno altaDeNegocio(long negocioId, String estado, String correo, String nombre, String telefono) {
        llamadasDeAlta++;
        if (caida.get()) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
        if (negociosCreados.contains(negocioId)) {
            return new Dueno(true, null, null);
        }
        if (!correosConCuenta.add(correo.toLowerCase())) {
            throw new ErrorNegocio(CodigoError.CORREO_YA_EXISTE);
        }
        negociosCreados.add(negocioId);
        return new Dueno(false, 100 + negocioId, "Temp-" + negocioId + "-ABCDEF");
    }

    @Override
    public synchronized void confirmarEstado(SobreEvento evento) {
        if (caida.get() || confirmacionCaida.get()) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
        estadosConfirmados.add(evento);
    }

    @Override
    public synchronized List<DuenoActual> duenos(long negocioId) {
        if (caida.get()) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
        return List.copyOf(duenos);
    }

    @Override
    public synchronized DuenoReemplazado reemplazarDueno(long adminCuentaId, long negocioId, long membresiaId, String nombre, String correo, String telefono) {
        if (caida.get()) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
        if (duenos.stream().noneMatch(d -> d.membresiaId() == membresiaId)) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        if (!correosConCuenta.add(correo.toLowerCase())) {
            throw new ErrorNegocio(CodigoError.CORREO_YA_EXISTE);
        }
        reemplazos.add(membresiaId + ":" + correo);
        return new DuenoReemplazado(membresiaId, 500 + membresiaId, "Temp-NUEVA-XYZ123", 7);
    }

    @Override
    public synchronized List<MiembroActual> miembros(long negocioId) {
        if (caida.get()) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
        return List.copyOf(miembros);
    }

    @Override
    public synchronized AccesoRecuperado recuperarAcceso(long adminCuentaId, long negocioId, long membresiaId, String correoNuevo) {
        if (caida.get()) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
        if (miembros.stream().noneMatch(x -> x.membresiaId() == membresiaId)) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        boolean cambia = correoNuevo != null && !correoNuevo.isBlank();
        if (cambia && !correosConCuenta.add(correoNuevo.toLowerCase())) {
            throw new ErrorNegocio(CodigoError.CORREO_YA_EXISTE);
        }
        recuperaciones.add(membresiaId + ":" + (cambia ? correoNuevo : ""));
        return new AccesoRecuperado(membresiaId, 600 + membresiaId, "Temp-RECUP-123456", 7, cambia);
    }
}
