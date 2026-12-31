import { inject, Injectable, signal } from '@angular/core';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { catalogoLocales } from '@stockapp/api-client/inventario-negocio/functions';
import { Local } from '@stockapp/api-client/inventario-negocio/models/local';
import { Sesion } from './sesion';

/**
 * El local con el que se trabaja (FE-12). Se limita a los locales del usuario y se recuerda por dispositivo y negocio
 * (solo el identificador, nada más; sección 3.3).
 */
@Injectable({ providedIn: 'root' })
export class LocalActivo {
  private readonly api = inject(Api);
  private readonly sesion = inject(Sesion);

  readonly locales = signal<Local[]>([]);
  readonly activo = signal<Local | null>(null);
  readonly cargado = signal(false);

  private clave(): string {
    return `local:${this.sesion.yo()?.negocioId ?? 0}`;
  }

  async cargar(): Promise<void> {
    const todos = await this.api.invoke(catalogoLocales, { soloActivos: true });
    const permitidos = this.sesion.yo()?.locales ?? [];
    // un empleado ve solo sus locales; los dueños (sin restricción) ven todos
    const visibles =
      permitidos.length > 0 ? todos.filter((l) => permitidos.includes(l.id ?? -1)) : todos;
    this.locales.set(visibles);
    const recordado = Number(localStorage.getItem(this.clave()));
    this.activo.set(visibles.find((l) => l.id === recordado) ?? visibles[0] ?? null);
    this.cargado.set(true);
  }

  elegir(id: number): void {
    const local = this.locales().find((l) => l.id === id);
    if (local) {
      this.activo.set(local);
      localStorage.setItem(this.clave(), String(id));
    }
  }
}
