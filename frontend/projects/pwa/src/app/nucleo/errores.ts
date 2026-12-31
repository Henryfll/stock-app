import { HttpErrorResponse } from '@angular/common/http';

/** Error del API (`application/problem+json`): la app decide por `code`, nunca por el texto (sección 7). */
export class ErrorApi extends Error {
  constructor(
    readonly code: string,
    readonly estado: number,
    mensaje: string,
    readonly campos: { campo: string; mensaje: string }[] = [],
    readonly correlacion: string | null = null,
    /** Propiedades extra del problema (por ejemplo `productoId` y `disponible` en STOCK_INSUFICIENTE). */
    readonly datos: Record<string, unknown> = {},
  ) {
    super(mensaje);
  }

  /** Mensaje de un campo concreto del formulario, si el servidor lo señaló. */
  deCampo(campo: string): string | null {
    return this.campos.find((c) => c.campo === campo)?.mensaje ?? null;
  }
}

/** Texto para el usuario por código; lo que no se conoce muestra un mensaje genérico con el identificador de soporte. */
const MENSAJES: Record<string, string> = {
  CREDENCIALES_INVALIDAS: 'Correo o contraseña incorrectos.',
  CUENTA_BLOQUEADA: 'Demasiados intentos. Intenta de nuevo en 15 minutos.',
  CLAVE_TEMPORAL_VENCIDA: 'La contraseña temporal venció. Pide una nueva a tu dueño o a soporte.',
  ENLACE_INVALIDO: 'El enlace no es válido o ya venció. Pide uno nuevo.',
  NO_AUTENTICADO: 'Tu sesión terminó. Ingresa de nuevo.',
  PERMISO_DENEGADO: 'No tienes permiso para hacer esto.',
  NEGOCIO_SUSPENDIDO: 'Tu negocio está suspendido. Comunícate con soporte.',
  STOCK_INSUFICIENTE: 'No hay stock suficiente.',
  CODIGO_DUPLICADO: 'Ese código ya está en uso.',
  CORREO_YA_EXISTE: 'Ese correo ya está en uso.',
  VALIDACION: 'Hay datos que debes corregir.',
  VALOR_INVALIDO: 'El valor no es válido.',
  DEMASIADAS_PETICIONES: 'Demasiados intentos. Espera un minuto e inténtalo de nuevo.',
  CLIENTE_DESACTUALIZADO: 'Hay una versión nueva de la app. Recarga para continuar.',
  SERVICIO_NO_DISPONIBLE: 'El servicio no está disponible. Intenta de nuevo en un momento.',
};

export function mensajeDe(error: unknown): string {
  if (error instanceof ErrorApi) {
    const conocido = MENSAJES[error.code];
    if (conocido) {
      return error.code === 'VALIDACION' && error.message ? error.message : conocido;
    }
    return error.message || mensajeGenerico(error.correlacion);
  }
  return 'Revisa tu conexión e inténtalo de nuevo.';
}

function mensajeGenerico(correlacion: string | null): string {
  return (
    'Ocurrió un error inesperado.' +
    (correlacion ? ` Si se repite, avisa a soporte con este código: ${correlacion}.` : '')
  );
}

/** Convierte la respuesta HTTP en un error tipado; sin respuesta (sin red) devuelve `code = SIN_CONEXION`. */
export function aErrorApi(e: HttpErrorResponse): ErrorApi {
  const correlacion = e.headers?.get('X-Correlation-Id') ?? null;
  if (e.status === 0) {
    return new ErrorApi(
      'SIN_CONEXION',
      0,
      'No hay conexión con el servidor. Revisa tu internet.',
      [],
      correlacion,
    );
  }
  const cuerpo = e.error as {
    code?: string;
    detail?: string;
    errores?: { campo: string; mensaje: string }[];
  } | null;
  const code =
    cuerpo && typeof cuerpo === 'object' && cuerpo.code
      ? cuerpo.code
      : e.status === 401
        ? 'NO_AUTENTICADO'
        : `HTTP_${e.status}`;
  return new ErrorApi(
    code,
    e.status,
    cuerpo?.detail ?? '',
    cuerpo?.errores ?? [],
    correlacion,
    cuerpo && typeof cuerpo === 'object' ? (cuerpo as Record<string, unknown>) : {},
  );
}
