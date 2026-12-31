import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { VERSION_APP } from './configuracion';
import { aErrorApi } from './errores';
import { Sesion } from './sesion';

/** Credenciales (cookie de sesión), anti-CSRF, versión del cliente y correlación en cada petición al API. */
export const interceptorDeApi: HttpInterceptorFn = (peticion, siguiente) => {
  if (!peticion.url.startsWith('/api/')) {
    return siguiente(peticion);
  }
  return siguiente(
    peticion.clone({
      withCredentials: true,
      setHeaders: {
        'X-App-Requested-By': 'stockapp',
        'X-App-Version': VERSION_APP,
        'X-Correlation-Id': crypto.randomUUID(),
      },
    }),
  );
};

/** Convierte los errores HTTP en `ErrorApi` y aplica lo transversal: sesión vencida, cambio de contraseña y versión vieja. */
export const interceptorDeErrores: HttpInterceptorFn = (peticion, siguiente) => {
  const router = inject(Router);
  const sesion = inject(Sesion);
  return siguiente(peticion).pipe(
    catchError((e: unknown) => {
      if (!(e instanceof HttpErrorResponse)) {
        return throwError(() => e);
      }
      const error = aErrorApi(e);
      // el ingreso y la lectura inicial de la sesión (`/cuenta/yo`) devuelven 401 de forma normal cuando no hay sesión
      const esDeAcceso = peticion.url.includes('/auth/') || peticion.url.endsWith('/cuenta/yo');
      if (error.code === 'NO_AUTENTICADO' && !esDeAcceso) {
        sesion.olvidar();
        void router.navigate(['/ingreso'], { queryParams: { motivo: 'sesion' } });
      } else if (
        error.code === 'CAMBIO_CONTRASENA_REQUERIDO' ||
        error.code === 'TERMINOS_PENDIENTES'
      ) {
        void router.navigate(['/primer-ingreso']);
      } else if (error.code === 'NEGOCIO_SUSPENDIDO') {
        sesion.marcarBloqueado();
        void router.navigate(['/bloqueado']);
      } else if (error.code === 'CLIENTE_DESACTUALIZADO') {
        sesion.marcarDesactualizado();
      }
      return throwError(() => error);
    }),
  );
};
