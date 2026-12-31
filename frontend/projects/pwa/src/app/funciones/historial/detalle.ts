import { ChangeDetectionStrategy, Component, inject, input, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { ventasAnular, ventasVer } from '@stockapp/api-client/inventario-negocio/functions';
import { Venta } from '@stockapp/api-client/inventario-negocio/models/venta';
import { Cantidad, Dinero } from '../../nucleo/dinero';
import { mensajeDe } from '../../nucleo/errores';
import { PuedeDirective } from '../../nucleo/puede.directive';
import { Sesion } from '../../nucleo/sesion';
import { horaLocal } from './fechas';

/** Una venta con sus líneas; quien tiene permiso puede anularla con un motivo (FE-25 y FE-26). */
@Component({
  selector: 'app-venta-detalle',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton, RouterLink, PuedeDirective],
  template: `
    <main class="pagina">
      <a routerLink="/ventas">← Ventas</a>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (venta(); as v) {
        <h1>Venta N.º {{ v.numero }}</h1>
        <p>
          {{ hora(v.fecha) }} · {{ v.formaPago }}
          @if (v.cliente) {
            · {{ v.cliente }}
          }
        </p>
        @if (v.anulada) {
          <p class="error" role="status">
            Anulada el {{ hora(v.anuladaEn) }}. Motivo: {{ v.motivoAnulacion }}
          </p>
        }
        <ul class="lineas" aria-label="Productos">
          @for (l of v.lineas; track l.id) {
            <li>
              <strong>{{ l.producto }}</strong>
              @if (l.presentacion) {
                <span> · {{ l.presentacion }}</span>
              }
              <span>{{ cantidad(l.cantidad) }} × {{ dinero(l.precioSinIva) }}</span>
              <span>{{ dinero(l.total) }}</span>
            </li>
          }
        </ul>
        <dl class="totales">
          <div>
            <dt>Subtotal</dt>
            <dd>{{ dinero(v.subtotal) }}</dd>
          </div>
          @if (v.descuento) {
            <div>
              <dt>Descuento</dt>
              <dd>−{{ dinero(v.descuento) }}</dd>
            </div>
          }
          <div>
            <dt>IVA</dt>
            <dd>{{ dinero(v.iva) }}</dd>
          </div>
          <div class="grande">
            <dt>Total</dt>
            <dd>{{ dinero(v.total) }}</dd>
          </div>
          @if (v.devuelto) {
            <div>
              <dt>Devuelto</dt>
              <dd>−{{ dinero(v.devuelto) }}</dd>
            </div>
          }
          @if (puedeVerCostos()) {
            <div>
              <dt>Utilidad</dt>
              <dd>{{ dinero(v.utilidad) }}</dd>
            </div>
          }
        </dl>

        @if (!v.anulada) {
          <a
            *puede="'REGISTRAR_DEVOLUCIONES'"
            mat-stroked-button
            [routerLink]="['/ventas', v.id, 'devolver']"
            >Registrar devolución</a
          >
          <ng-container *puede="'ANULAR_VENTAS'">
            @if (!anulando()) {
              <button mat-stroked-button type="button" (click)="anulando.set(true)">
                Anular venta
              </button>
            } @else {
              <form class="confirmacion" (submit)="$event.preventDefault(); anular()">
                <p>Anular la venta devuelve los productos al stock. No se puede deshacer.</p>
                <label for="motivo">Motivo</label>
                <input
                  id="motivo"
                  name="motivo"
                  autocomplete="off"
                  [ngModel]="motivo()"
                  (ngModelChange)="motivo.set($event)"
                />
                <button mat-flat-button type="submit" [disabled]="enviando()">
                  {{ enviando() ? 'Anulando…' : 'Confirmar anulación' }}
                </button>
                <button mat-button type="button" (click)="anulando.set(false)">Cancelar</button>
              </form>
            }
          </ng-container>
        }
      }
    </main>
  `,
})
export class VentaDetalle implements OnInit {
  readonly id = input.required<string>();

  private readonly api = inject(Api);
  private readonly sesion = inject(Sesion);
  protected readonly venta = signal<Venta | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly anulando = signal(false);
  protected readonly enviando = signal(false);
  protected readonly motivo = signal('');
  /** Se conserva hasta que la anulación se registra: reintentar no la duplica. */
  private operacionId = crypto.randomUUID();

  protected hora = horaLocal;
  protected puedeVerCostos = () => this.sesion.puede('VER_COSTOS_Y_UTILIDAD');

  protected dinero(n: number | undefined): string {
    return Dinero.desdeApi(n).formatear();
  }

  protected cantidad(n: number | undefined): string {
    return Cantidad.desdeApi(n).formatear();
  }

  async ngOnInit(): Promise<void> {
    try {
      this.venta.set(await this.api.invoke(ventasVer, { id: Number(this.id()) }));
    } catch (e) {
      this.error.set(mensajeDe(e));
    }
  }

  protected async anular(): Promise<void> {
    const motivo = this.motivo().trim();
    if (!motivo) {
      this.error.set('Escribe el motivo de la anulación.');
      return;
    }
    this.enviando.set(true);
    this.error.set(null);
    try {
      this.venta.set(
        await this.api.invoke(ventasAnular, {
          id: Number(this.id()),
          body: { operacionId: this.operacionId, motivo },
        }),
      );
      this.anulando.set(false);
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.enviando.set(false);
    }
  }
}
