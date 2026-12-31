import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { Sesion } from './sesion';

async function asegurar(sesion: Sesion): Promise<void> {
  if (!sesion.resuelta()) {
    await sesion.cargar();
  }
}

/** Rutas de la app: exige sesión; con el primer ingreso pendiente o el negocio bloqueado solo deja ver esos flujos. */
export const guardaDeApp: CanActivateFn = async () => {
  const sesion = inject(Sesion);
  const router = inject(Router);
  await asegurar(sesion);
  if (!sesion.autenticada()) {
    return router.createUrlTree(['/ingreso']);
  }
  if (sesion.bloqueado()) {
    return router.createUrlTree(['/bloqueado']);
  }
  if (sesion.primerIngresoPendiente()) {
    return router.createUrlTree(['/primer-ingreso']);
  }
  return true;
};

/** Pantallas para quien aún no tiene sesión (ingreso, recuperación): con sesión llevan al panel. */
export const guardaDeInvitado: CanActivateFn = async () => {
  const sesion = inject(Sesion);
  const router = inject(Router);
  await asegurar(sesion);
  return sesion.autenticada() ? router.createUrlTree(['/']) : true;
};

/** El flujo obligatorio del primer ingreso: solo con sesión y mientras esté pendiente. */
export const guardaDePrimerIngreso: CanActivateFn = async () => {
  const sesion = inject(Sesion);
  const router = inject(Router);
  await asegurar(sesion);
  if (!sesion.autenticada()) {
    return router.createUrlTree(['/ingreso']);
  }
  return sesion.primerIngresoPendiente() ? true : router.createUrlTree(['/']);
};

/** Pantalla de negocio suspendido: solo para quien tenga sesión. */
export const guardaDeBloqueo: CanActivateFn = async () => {
  const sesion = inject(Sesion);
  const router = inject(Router);
  await asegurar(sesion);
  return sesion.autenticada() ? true : router.createUrlTree(['/ingreso']);
};

/** Una ruta que exige un permiso concreto; sin él vuelve al panel. */
export const exigirPermiso =
  (permiso: string): CanActivateFn =>
  () => {
    const sesion = inject(Sesion);
    return sesion.puede(permiso) ? true : inject(Router).createUrlTree(['/']);
  };
