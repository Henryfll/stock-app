import { ChangeDetectionStrategy, Component, inject, input, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { Router, RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { ventasDeCliente, ventasVer } from '@stockapp/api-client/inventario-negocio/functions';
import { Venta } from '@stockapp/api-client/inventario-negocio/models/venta';
import { Cantidad, Dinero } from '../../nucleo/dinero';
import { ErrorApi, mensajeDe } from '../../nucleo/errores';

interface Fila {
  ventaLineaId: number;
  producto: string;
  /** Lo que todavía se puede devolver de esta línea. */
  maximo: Cantidad;
  cantidad: string;
  problema?: string;
}

/** Devolución de un cliente sobre una venta: por líneas, con motivo y si el producto vuelve al stock (FE-27). */
@Component({
  selector: 'app-devolucion',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton, RouterLink],
  template: `
    <main class="pagina">
      <a [routerLink]="['/ventas', id()]">← Venta</a>
      <h1>Devolución</h1>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (venta(); as v) {
        <p>Venta N.º {{ v.numero }} · {{ dinero(v.total) }}</p>
        @if (v.anulada) {
          <p class="error" role="status">Esta venta está anulada: no admite devoluciones.</p>
        } @else if (filas().length === 0) {
          <p class="vacio">Ya se devolvió todo lo de esta venta.</p>
        } @else {
          <ul class="lineas" aria-label="Productos a devolver">
            @for (f of filas(); track f.ventaLineaId; let i = $index) {
              <li [class.con-problema]="f.problema">
                <strong>{{ f.producto }}</strong>
                <label [for]="'d' + i"
                  >Cantidad a devolver (máximo {{ f.maximo.formatear() }})</label
                >
                <input
                  [id]="'d' + i"
                  inputmode="decimal"
                  [value]="f.cantidad"
                  (input)="cambiar(i, $any($event.target).value)"
                />
                @if (f.problema) {
                  <p class="error" role="alert">{{ f.problema }}</p>
                }
              </li>
            }
          </ul>
          <label for="motivo">Motivo</label>
          <input
            id="motivo"
            name="motivo"
            autocomplete="off"
            [ngModel]="motivo()"
            (ngModelChange)="motivo.set($event)"
          />
          <label class="casilla">
            <input
              type="checkbox"
              name="stock"
              [ngModel]="regresaAlStock()"
              (ngModelChange)="regresaAlStock.set($event)"
            />
            El producto está en buen estado y vuelve al stock
          </label>
          <button mat-flat-button type="button" [disabled]="enviando()" (click)="devolver()">
            {{ enviando() ? 'Registrando…' : 'Registrar devolución' }}
          </button>
        }
      }
    </main>
  `,
})
export class DevolucionCliente implements OnInit {
  readonly id = input.required<string>();
  private readonly api = inject(Api);
  private readonly router = inject(Router);
  protected readonly venta = signal<Venta | null>(null);
  protected readonly filas = signal<Fila[]>([]);
  protected readonly motivo = signal('');
  protected readonly regresaAlStock = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly enviando = signal(false);
  /** Se conserva hasta que la devolución se registra: reintentar no la duplica. */
  private operacionId = crypto.randomUUID();

  protected dinero(n: number | undefined): string {
    return Dinero.desdeApi(n).formatear();
  }

  async ngOnInit(): Promise<void> {
    try {
      const v = await this.api.invoke(ventasVer, { id: Number(this.id()) });
      this.venta.set(v);
      this.filas.set(
        (v.lineas ?? [])
          .map((l) => ({
            ventaLineaId: l.id!,
            producto: l.producto ?? '',
            maximo: Cantidad.desdeApi(l.cantidad).menos(Cantidad.desdeApi(l.devuelta)),
            cantidad: '',
          }))
          .filter((f) => f.maximo.esMayorQue(Cantidad.CERO)),
      );
    } catch (e) {
      this.error.set(mensajeDe(e));
    }
  }

  protected cambiar(i: number, valor: string): void {
    this.filas.update((fs) =>
      fs.map((f, j) => (j === i ? { ...f, cantidad: valor, problema: undefined } : f)),
    );
  }

  protected async devolver(): Promise<void> {
    this.error.set(null);
    let ok = true;
    const elegidas: { ventaLineaId: number; cantidad: number }[] = [];
    this.filas.update((fs) =>
      fs.map((f) => {
        if (f.cantidad.trim() === '') {
          return f;
        }
        const c = Cantidad.desdeTexto(f.cantidad);
        let problema: string | undefined;
        if (!c) {
          problema = 'La cantidad debe ser mayor que cero, con hasta tres decimales.';
        } else if (c.esMayorQue(f.maximo)) {
          problema = `Solo se pueden devolver ${f.maximo.formatear()}.`;
        } else {
          elegidas.push({ ventaLineaId: f.ventaLineaId, cantidad: c.aApi() });
        }
        ok = ok && !problema;
        return { ...f, problema };
      }),
    );
    if (this.motivo().trim() === '') {
      this.error.set('Escribe el motivo de la devolución.');
      return;
    }
    if (!ok) {
      return;
    }
    if (elegidas.length === 0) {
      this.error.set('Indica la cantidad de al menos un producto.');
      return;
    }
    this.enviando.set(true);
    try {
      await this.api.invoke(ventasDeCliente, {
        body: {
          operacionId: this.operacionId,
          ventaId: Number(this.id()),
          motivo: this.motivo().trim(),
          regresaAlStock: this.regresaAlStock(),
          lineas: elegidas,
        },
      });
      await this.router.navigate(['/ventas', this.id()]);
    } catch (e) {
      this.error.set(
        e instanceof ErrorApi && e.code === 'VALOR_INVALIDO' ? e.message : mensajeDe(e),
      );
    } finally {
      this.enviando.set(false);
    }
  }
}
