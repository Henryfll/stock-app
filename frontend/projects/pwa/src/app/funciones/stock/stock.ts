import { ChangeDetectionStrategy, Component, effect, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { PuedeDirective } from '../../nucleo/puede.directive';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { inventarioStockDelLocal } from '@stockapp/api-client/inventario-negocio/functions';
import { StockLocal } from '@stockapp/api-client/inventario-negocio/models/stock-local';
import { Cantidad } from '../../nucleo/dinero';
import { mensajeDe } from '../../nucleo/errores';
import { LocalActivo } from '../../nucleo/local-activo';

const TAMANO = 30;

/** Existencias del local activo, con los productos bajo el mínimo a la vista (FE-40). */
@Component({
  selector: 'app-stock',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton, RouterLink, PuedeDirective],
  template: `
    <main class="pagina">
      <h1>Stock</h1>
      <p class="acciones">
        <a *puede="'REGISTRAR_ENTRADAS'" mat-stroked-button routerLink="/entradas"
          >Registrar entrada</a
        >
        <a *puede="'DAR_DE_BAJA'" mat-stroked-button routerLink="/bajas">Dar de baja</a>
        <a *puede="'TRANSFERIR'" mat-stroked-button routerLink="/transferencias">Transferir</a>
        <a *puede="'HACER_CONTEOS'" mat-stroked-button routerLink="/conteos">Conteos</a>
      </p>
      @if (locales.locales().length > 1) {
        <label for="local">Local</label>
        <select
          id="local"
          [ngModel]="locales.activo()?.id"
          (ngModelChange)="locales.elegir(+$event)"
        >
          @for (l of locales.locales(); track l.id) {
            <option [ngValue]="l.id">{{ l.nombre }}</option>
          }
        </select>
      } @else if (locales.activo(); as l) {
        <p class="local">
          Local: <strong>{{ l.nombre }}</strong>
        </p>
      }
      <form class="busqueda" (submit)="$event.preventDefault(); cargar(0)">
        <label for="q">Buscar</label>
        <input
          id="q"
          name="q"
          type="search"
          autocomplete="off"
          [ngModel]="q()"
          (ngModelChange)="q.set($event)"
        />
        <button mat-stroked-button type="submit">Buscar</button>
      </form>
      <label class="casilla">
        <input
          type="checkbox"
          [ngModel]="soloReponer()"
          (ngModelChange)="soloReponer.set($event); cargar(0)"
          name="reponer"
        />
        Solo lo que hay que reponer
      </label>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (cargado() && items().length === 0) {
        <p class="vacio">
          {{
            soloReponer() ? 'Nada por reponer.' : 'No hay productos con existencias registradas.'
          }}
        </p>
      }
      <ul class="tabla" aria-label="Existencias">
        @for (s of items(); track s.productoId) {
          <li [class.reponer]="s.bajoMinimo">
            <strong>{{ s.nombre }}</strong>
            <span>
              {{ cantidad(s.cantidad) }} {{ s.unidad }}
              @if (s.bajoMinimo) {
                <em class="etiqueta">Reponer (mínimo {{ cantidad(s.minimo) }})</em>
              }
            </span>
          </li>
        }
      </ul>
      <nav class="paginas" aria-label="Páginas">
        <button mat-button type="button" [disabled]="pagina() === 0" (click)="cargar(pagina() - 1)">
          Anterior
        </button>
        <span>Página {{ pagina() + 1 }} de {{ paginasTotales() }}</span>
        <button
          mat-button
          type="button"
          [disabled]="pagina() + 1 >= paginasTotales()"
          (click)="cargar(pagina() + 1)"
        >
          Siguiente
        </button>
      </nav>
    </main>
  `,
})
export class Stock {
  private readonly api = inject(Api);
  protected readonly locales = inject(LocalActivo);
  protected readonly q = signal('');
  protected readonly soloReponer = signal(false);
  protected readonly items = signal<StockLocal[]>([]);
  protected readonly pagina = signal(0);
  protected readonly paginasTotales = signal(1);
  protected readonly cargado = signal(false);
  protected readonly error = signal<string | null>(null);

  constructor() {
    if (!this.locales.cargado()) {
      void this.locales.cargar().catch((e) => this.error.set(mensajeDe(e)));
    }
    // se vuelve a leer al cambiar de local
    effect(() => {
      if (this.locales.activo()) {
        void this.cargar(0);
      }
    });
  }

  protected cantidad(n: number | undefined): string {
    return Cantidad.desdeApi(n).formatear();
  }

  protected async cargar(pagina: number): Promise<void> {
    const local = this.locales.activo();
    if (!local?.id) {
      return;
    }
    this.error.set(null);
    try {
      const r = await this.api.invoke(inventarioStockDelLocal, {
        localId: local.id,
        soloReponer: this.soloReponer() || undefined,
        q: this.q().trim() || undefined,
        pagina,
        tamano: TAMANO,
      });
      this.items.set(r.items ?? []);
      this.pagina.set(r.pagina ?? pagina);
      this.paginasTotales.set(Math.max(1, Math.ceil((r.total ?? 0) / TAMANO)));
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.cargado.set(true);
    }
  }
}
