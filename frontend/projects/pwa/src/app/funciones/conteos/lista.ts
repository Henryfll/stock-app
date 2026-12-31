import { ChangeDetectionStrategy, Component, inject, OnInit, signal } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { Router, RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import {
  inventarioIniciarConteo,
  inventarioListarConteos,
} from '@stockapp/api-client/inventario-negocio/functions';
import { Conteo } from '@stockapp/api-client/inventario-negocio/models/conteo';
import { mensajeDe } from '../../nucleo/errores';
import { LocalActivo } from '../../nucleo/local-activo';
import { horaLocal } from '../historial/fechas';

export const ESTADOS_CONTEO: Record<string, string> = {
  ABIERTO: 'Contando',
  ENVIADO: 'Esperando aprobación',
  APROBADO: 'Aprobado',
  CANCELADO: 'Cancelado',
};

/** Conteos físicos del inventario (FE-54): retomar uno abierto o empezar otro en el local activo. */
@Component({
  selector: 'app-conteos',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MatButton, RouterLink],
  template: `
    <main class="pagina">
      <h1>Conteos de inventario</h1>
      @if (locales.activo(); as l) {
        <p class="local">
          Local: <strong>{{ l.nombre }}</strong>
        </p>
        <button mat-flat-button type="button" [disabled]="iniciando()" (click)="iniciar()">
          {{ iniciando() ? 'Iniciando…' : 'Empezar un conteo' }}
        </button>
      }
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (cargado() && items().length === 0) {
        <p class="vacio">Todavía no hay conteos.</p>
      }
      <ul class="tabla" aria-label="Conteos">
        @for (c of items(); track c.id) {
          <li>
            <a [routerLink]="['/conteos', c.id]">
              <strong>Conteo {{ c.id }} · {{ local(c.localId) }}</strong>
              <span>{{ hora(c.horaCorte) }} · {{ estado(c.estado) }}</span>
            </a>
          </li>
        }
      </ul>
    </main>
  `,
})
export class Conteos implements OnInit {
  private readonly api = inject(Api);
  private readonly router = inject(Router);
  protected readonly locales = inject(LocalActivo);
  protected readonly items = signal<Conteo[]>([]);
  protected readonly cargado = signal(false);
  protected readonly iniciando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected hora = horaLocal;

  protected estado = (e: string | undefined) => ESTADOS_CONTEO[e ?? ''] ?? e ?? '';
  protected local = (id: number | undefined) =>
    this.locales.locales().find((l) => l.id === id)?.nombre ?? `Local ${id}`;

  async ngOnInit(): Promise<void> {
    try {
      if (!this.locales.cargado()) {
        await this.locales.cargar();
      }
      this.items.set(await this.api.invoke(inventarioListarConteos, {}));
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.cargado.set(true);
    }
  }

  protected async iniciar(): Promise<void> {
    const local = this.locales.activo();
    if (!local?.id || this.iniciando()) {
      return;
    }
    this.iniciando.set(true);
    this.error.set(null);
    try {
      const c = await this.api.invoke(inventarioIniciarConteo, { body: { localId: local.id } });
      await this.router.navigate(['/conteos', c.id]);
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.iniciando.set(false);
    }
  }
}
