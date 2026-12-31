import { ChangeDetectionStrategy, Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import {
  catalogoActivarCategoria,
  catalogoCategorias,
  catalogoCrearCategoria,
  catalogoDesactivarCategoria,
  catalogoRenombrarCategoria,
} from '@stockapp/api-client/inventario-negocio/functions';
import { Categoria } from '@stockapp/api-client/inventario-negocio/models/categoria';
import { mensajeDe } from '../../nucleo/errores';

/** Categorías de productos: crear, renombrar, desactivar y reactivar (FE-35). */
@Component({
  selector: 'app-categorias',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton],
  template: `
    <main class="pagina">
      <h1>Categorías</h1>
      <form class="busqueda" (submit)="$event.preventDefault(); crear()">
        <label for="nueva">Nueva categoría</label>
        <input
          id="nueva"
          name="nueva"
          autocomplete="off"
          [ngModel]="nueva()"
          (ngModelChange)="nueva.set($event)"
        />
        <button mat-flat-button type="submit" [disabled]="ocupado()">Agregar</button>
      </form>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (cargado() && items().length === 0) {
        <p class="vacio">Todavía no hay categorías.</p>
      }
      <ul class="tabla" aria-label="Categorías">
        @for (c of items(); track c.id) {
          <li [class.anulada]="!c.activa">
            @if (editando() === c.id) {
              <form (submit)="$event.preventDefault(); guardar(c)">
                <label [for]="'n' + c.id">Nombre</label>
                <input
                  [id]="'n' + c.id"
                  [name]="'n' + c.id"
                  autocomplete="off"
                  [ngModel]="nombre()"
                  (ngModelChange)="nombre.set($event)"
                />
                <button mat-flat-button type="submit" [disabled]="ocupado()">Guardar</button>
                <button mat-button type="button" (click)="editando.set(null)">Cancelar</button>
              </form>
            } @else {
              <strong>{{ c.nombre }}</strong>
              @if (!c.activa) {
                <em class="etiqueta">Desactivada</em>
              }
              <button mat-button type="button" (click)="editar(c)">Renombrar</button>
              <button mat-button type="button" [disabled]="ocupado()" (click)="cambiarEstado(c)">
                {{ c.activa ? 'Desactivar' : 'Reactivar' }}
              </button>
            }
          </li>
        }
      </ul>
    </main>
  `,
})
export class Categorias implements OnInit {
  private readonly api = inject(Api);
  protected readonly items = signal<Categoria[]>([]);
  protected readonly nueva = signal('');
  protected readonly nombre = signal('');
  protected readonly editando = signal<number | null>(null);
  protected readonly cargado = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): Promise<void> {
    return this.recargar();
  }

  private async recargar(): Promise<void> {
    try {
      this.items.set(await this.api.invoke(catalogoCategorias, { soloActivas: false }));
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.cargado.set(true);
    }
  }

  protected editar(c: Categoria): void {
    this.editando.set(c.id!);
    this.nombre.set(c.nombre ?? '');
  }

  private async hacer(f: () => Promise<unknown>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await f();
      await this.recargar();
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async crear(): Promise<void> {
    const nombre = this.nueva().trim();
    if (!nombre) {
      this.error.set('Escribe el nombre de la categoría.');
      return;
    }
    await this.hacer(async () => {
      await this.api.invoke(catalogoCrearCategoria, { body: { nombre } });
      this.nueva.set('');
    });
  }

  protected async guardar(c: Categoria): Promise<void> {
    const nombre = this.nombre().trim();
    if (!nombre) {
      this.error.set('Escribe el nombre de la categoría.');
      return;
    }
    await this.hacer(async () => {
      await this.api.invoke(catalogoRenombrarCategoria, { id: c.id!, body: { nombre } });
      this.editando.set(null);
    });
  }

  protected cambiarEstado(c: Categoria): Promise<void> {
    return this.hacer(() =>
      c.activa
        ? this.api.invoke(catalogoDesactivarCategoria, { id: c.id! })
        : this.api.invoke(catalogoActivarCategoria, { id: c.id! }),
    );
  }
}
