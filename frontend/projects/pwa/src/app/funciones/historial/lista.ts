import { ChangeDetectionStrategy, Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { ventasListar } from '@stockapp/api-client/inventario-negocio/functions';
import { ResumenVenta } from '@stockapp/api-client/inventario-negocio/models/resumen-venta';
import { Dinero } from '../../nucleo/dinero';
import { mensajeDe } from '../../nucleo/errores';
import { LocalActivo } from '../../nucleo/local-activo';
import { fechaLocal, horaLocal } from './fechas';

/** Ventas registradas (FE-24): por defecto las de hoy en el local activo, con «ver más» por cursor. */
@Component({
  selector: 'app-historial',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton, RouterLink],
  template: `
    <main class="pagina">
      <h1>Ventas</h1>
      <form class="busqueda" (submit)="$event.preventDefault(); cargar(true)">
        <label for="desde">Desde</label>
        <input
          id="desde"
          name="desde"
          type="date"
          [ngModel]="desde()"
          (ngModelChange)="desde.set($event)"
        />
        <label for="hasta">Hasta</label>
        <input
          id="hasta"
          name="hasta"
          type="date"
          [ngModel]="hasta()"
          (ngModelChange)="hasta.set($event)"
        />
        <label for="numero">N.º de venta</label>
        <input
          id="numero"
          name="numero"
          inputmode="numeric"
          [ngModel]="numero()"
          (ngModelChange)="numero.set($event)"
        />
        <label class="casilla"
          ><input
            type="checkbox"
            name="anuladas"
            [ngModel]="anuladas()"
            (ngModelChange)="anuladas.set($event)"
          />
          Solo anuladas</label
        >
        <button mat-flat-button type="submit">Buscar</button>
      </form>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (cargado() && items().length === 0) {
        <p class="vacio">No hay ventas en este período.</p>
      }
      <ul class="tabla" aria-label="Ventas">
        @for (v of items(); track v.id) {
          <li [class.anulada]="v.anulada">
            <a [routerLink]="['/ventas', v.id]">
              <strong>N.º {{ v.numero }} · {{ dinero(v.total) }}</strong>
              <span
                >{{ hora(v.fecha) }} · {{ v.formaPago }}
                @if (v.cliente) {
                  · {{ v.cliente }}
                }
              </span>
              @if (v.anulada) {
                <em class="etiqueta">Anulada</em>
              }
            </a>
          </li>
        }
      </ul>
      @if (siguiente() !== null) {
        <button mat-stroked-button type="button" (click)="cargar(false)">Ver más</button>
      }
    </main>
  `,
})
export class Historial implements OnInit {
  private readonly api = inject(Api);
  private readonly locales = inject(LocalActivo);

  protected readonly desde = signal(fechaLocal());
  protected readonly hasta = signal(fechaLocal());
  protected readonly numero = signal('');
  protected readonly anuladas = signal(false);
  protected readonly items = signal<ResumenVenta[]>([]);
  protected readonly siguiente = signal<number | null>(null);
  protected readonly cargado = signal(false);
  protected readonly error = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    try {
      if (!this.locales.cargado()) {
        await this.locales.cargar();
      }
    } catch (e) {
      this.error.set(mensajeDe(e));
    }
    await this.cargar(true);
  }

  protected dinero(n: number | undefined): string {
    return Dinero.desdeApi(n).formatear();
  }

  protected hora = horaLocal;

  protected async cargar(desdeCero: boolean): Promise<void> {
    this.error.set(null);
    const numero = Number(this.numero());
    try {
      const r = await this.api.invoke(ventasListar, {
        localId: this.locales.activo()?.id,
        desde: this.desde() || undefined,
        hasta: this.hasta() || undefined,
        numero: this.numero().trim() !== '' && Number.isInteger(numero) ? numero : undefined,
        anuladas: this.anuladas() || undefined,
        cursor: desdeCero ? undefined : (this.siguiente() ?? undefined),
        limite: 30,
      });
      this.items.update((actual) =>
        desdeCero ? (r.items ?? []) : [...actual, ...(r.items ?? [])],
      );
      this.siguiente.set(r.siguiente ?? null);
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.cargado.set(true);
    }
  }
}
