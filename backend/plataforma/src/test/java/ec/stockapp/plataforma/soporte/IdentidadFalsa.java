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

    public void reiniciar() {
        caida.set(false);
        confirmacionCaida.set(false);
        correosConCuenta.clear();
        negociosCreados.clear();
        estadosConfirmados.clear();
        llamadasDeAlta = 0;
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
}
