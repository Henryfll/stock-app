import { ChangeDetectionStrategy, Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { productosBuscar } from '@stockapp/api-client/inventario-negocio/functions';
import { Producto } from '@stockapp/api-client/inventario-negocio/models/producto';
import { Dinero } from '../../nucleo/dinero';
import { mensajeDe } from '../../nucleo/errores';
import { PuedeDirective } from '../../nucleo/puede.directive';

const TAMANO = 20;

@Component({
  selector: 'app-productos',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton, RouterLink, PuedeDirective],
  template: `
    <main class="pagina">
      <h1>Productos</h1>
      <form class="busqueda" (submit)="$event.preventDefault(); buscar(0)">
        <label for="q">Buscar por nombre o código</label>
        <input
          id="q"
          name="q"
          type="search"
          autocomplete="off"
          [ngModel]="q()"
          (ngModelChange)="q.set($event)"
        />
        <button mat-stroked-button type="submit">Buscar</button>
        <a *puede="'GESTIONAR_PRODUCTOS'" mat-flat-button routerLink="/productos/nuevo"
          >Nuevo producto</a
        >
      </form>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (cargado() && items().length === 0) {
        <p class="vacio">No encontramos productos.</p>
      }
      <ul class="tabla" aria-label="Productos">
        @for (p of items(); track p.id) {
          <li>
            <a [routerLink]="['/productos', p.id]">
              <strong>{{ p.nombre }}</strong>
              <span>{{ p.categoria }} · {{ p.codigoPrincipal }}</span>
              <span>{{ precio(p.precioFinal) }}</span>
            </a>
          </li>
        }
      </ul>
      <nav class="paginas" aria-label="Páginas">
        <button mat-button type="button" [disabled]="pagina() === 0" (click)="buscar(pagina() - 1)">
          Anterior
        </button>
        <span>Página {{ pagina() + 1 }} de {{ paginasTotales() }}</span>
        <button
          mat-button
          type="button"
          [disabled]="pagina() + 1 >= paginasTotales()"
          (click)="buscar(pagina() + 1)"
        >
          Siguiente
        </button>
      </nav>
    </main>
  `,
})
export class Productos implements OnInit {
  private readonly api = inject(Api);
  protected readonly q = signal('');
  protected readonly items = signal<Producto[]>([]);
  protected readonly pagina = signal(0);
  protected readonly paginasTotales = signal(1);
  protected readonly cargado = signal(false);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): Promise<void> {
    return this.buscar(0);
  }

  protected precio(n: number | undefined): string {
    return Dinero.desdeApi(n).formatear();
  }

  protected async buscar(pagina: number): Promise<void> {
    this.error.set(null);
    try {
      const r = await this.api.invoke(productosBuscar, {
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
