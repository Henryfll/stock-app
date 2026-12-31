import { computed, inject, Injectable, signal } from '@angular/core';
import { Api as ApiAcceso } from '@stockapp/api-client/gateway-auth/api';
import { authLogin, authLogout, cuentaYo } from '@stockapp/api-client/gateway-auth/functions';
import { Yo } from '@stockapp/api-client/gateway-auth/models/yo';

/**
 * Quién es el usuario y qué puede hacer (FE-10). Todo sale del servidor; vive solo en memoria, nunca en `localStorage`
 * ni en caché (sección 3.3). La interfaz oculta lo que no se puede hacer, pero el servidor vuelve a validar.
 */
@Injectable({ providedIn: 'root' })
export class Sesion {
  private readonly api = inject(ApiAcceso);

  readonly yo = signal<Yo | null>(null);
  /** `false` hasta que se intentó leer la sesión una vez (evita parpadeos de la pantalla de ingreso). */
  readonly resuelta = signal(false);
  readonly bloqueado = signal(false);
  readonly desactualizado = signal(false);

  readonly autenticada = computed(() => this.yo() !== null);
  readonly esDueno = computed(() => this.yo()?.esDueno === true);
  readonly primerIngresoPendiente = computed(() => {
    const yo = this.yo();
    return yo !== null && (yo.claveTemporal === true || yo.terminosPendientes === true);
  });
  private readonly permisos = computed(() => new Set(this.yo()?.permisos ?? []));

  /** El servidor entrega la lista efectiva de permisos del rol (el dueño recibe los suyos). */
  puede(permiso: string): boolean {
    return this.permisos().has(permiso);
  }

  /** Lee la sesión actual; sin sesión (401) deja al usuario como no autenticado. */
  async cargar(): Promise<void> {
    try {
      const yo = await this.api.invoke(cuentaYo);
      this.yo.set(yo);
      this.bloqueado.set(yo.estadoNegocio === 'SUSPENDIDO' || yo.estadoNegocio === 'DADO_DE_BAJA');
    } catch {
      this.yo.set(null);
    } finally {
      this.resuelta.set(true);
    }
  }

  async ingresar(correo: string, clave: string): Promise<void> {
    await this.api.invoke(authLogin, { body: { correo, clave } });
    await this.cargar();
  }

  async salir(): Promise<void> {
    try {
      await this.api.invoke(authLogout);
    } finally {
      this.olvidar();
    }
  }

  /** Quita todo el estado del usuario de la memoria (cierre de sesión o sesión vencida). */
  olvidar(): void {
    this.yo.set(null);
    this.bloqueado.set(false);
  }

  marcarBloqueado(): void {
    this.bloqueado.set(true);
  }

  marcarDesactualizado(): void {
    this.desactualizado.set(true);
  }
}
