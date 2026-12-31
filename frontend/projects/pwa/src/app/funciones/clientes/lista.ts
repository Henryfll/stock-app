import { ChangeDetectionStrategy, Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { ventasClientes } from '@stockapp/api-client/inventario-negocio/functions';
import { Cliente } from '@stockapp/api-client/inventario-negocio/models/cliente';
import { mensajeDe } from '../../nucleo/errores';
import { PuedeDirective } from '../../nucleo/puede.directive';

const TAMANO = 20;

@Component({
  selector: 'app-clientes',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton, RouterLink, PuedeDirective],
  template: `
    <main class="pagina">
      <h1>Clientes</h1>
      <form class="busqueda" (submit)="$event.preventDefault(); buscar(0)">
        <label for="q">Buscar por nombre o identificación</label>
        <input
          id="q"
          name="q"
          type="search"
          autocomplete="off"
          [ngModel]="q()"
          (ngModelChange)="q.set($event)"
        />
        <label class="casilla"
          ><input
            type="checkbox"
            name="inactivos"
            [ngModel]="verInactivos()"
            (ngModelChange)="verInactivos.set($event); buscar(0)"
          />
          Incluir desactivados</label
        >
        <button mat-stroked-button type="submit">Buscar</button>
        <a *puede="'GESTIONAR_CLIENTES'" mat-flat-button routerLink="/clientes/nuevo"
          >Nuevo cliente</a
        >
      </form>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (cargado() && items().length === 0) {
        <p class="vacio">No encontramos clientes.</p>
      }
      <ul class="tabla" aria-label="Clientes">
        @for (c of items(); track c.id) {
          <li [class.anulada]="!c.activo">
            <a [routerLink]="['/clientes', c.id]">
              <strong>{{ c.nombre }}</strong>
              <span
                >{{ c.identificacion }}
                @if (c.telefono) {
                  · {{ c.telefono }}
                }
              </span>
              @if (!c.activo) {
                <em class="etiqueta">Desactivado</em>
              }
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
export class Clientes implements OnInit {
  private readonly api = inject(Api);
  protected readonly q = signal('');
  protected readonly verInactivos = signal(false);
  protected readonly items = signal<Cliente[]>([]);
  protected readonly pagina = signal(0);
  protected readonly paginasTotales = signal(1);
  protected readonly cargado = signal(false);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): Promise<void> {
    return this.buscar(0);
  }

  protected async buscar(pagina: number): Promise<void> {
    this.error.set(null);
    try {
      const r = await this.api.invoke(ventasClientes, {
        q: this.q().trim() || undefined,
        soloActivos: !this.verInactivos(),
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
