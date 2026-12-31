import { ChangeDetectionStrategy, Component, inject, input, OnInit, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { Router, RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import {
  catalogoCategorias,
  catalogoCrearCategoria,
  catalogoUnidades,
  productosCrear,
  productosEditar,
  productosObtener,
  productosTarifas,
} from '@stockapp/api-client/inventario-negocio/functions';
import { Producto } from '@stockapp/api-client/inventario-negocio/models/producto';
import { Categoria } from '@stockapp/api-client/inventario-negocio/models/categoria';
import { Tarifa } from '@stockapp/api-client/inventario-negocio/models/tarifa';
import { Unidad } from '@stockapp/api-client/inventario-negocio/models/unidad';
import { Cantidad, Dinero } from '../../nucleo/dinero';
import { ErrorApi, mensajeDe } from '../../nucleo/errores';
import { Sesion } from '../../nucleo/sesion';
import { FotoProducto } from './foto';

/** Crear o editar un producto (FE-30 a FE-33). Con `id` en la ruta edita; sin él, crea. */
@Component({
  selector: 'app-producto-formulario',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, MatButton, RouterLink, FotoProducto],
  template: `
    <main class="pagina">
      <h1>{{ id() ? 'Editar producto' : 'Nuevo producto' }}</h1>
      <form [formGroup]="form" (ngSubmit)="guardar()" novalidate>
        <label for="nombre">Nombre</label>
        <input id="nombre" formControlName="nombre" autocomplete="off" />
        @if (visto('nombre')) {
          <p class="error">Escribe el nombre del producto.</p>
        }

        <label for="codigo">Código de barras o interno</label>
        <input id="codigo" formControlName="codigo" autocomplete="off" inputmode="numeric" />
        @if (visto('codigo')) {
          <p class="error">Escribe un código.</p>
        }

        <label for="categoria">Categoría</label>
        <select id="categoria" formControlName="categoriaId">
          <option [ngValue]="null">Elige una categoría</option>
          @for (c of categorias(); track c.id) {
            <option [ngValue]="c.id">{{ c.nombre }}</option>
          }
        </select>
        @if (visto('categoriaId')) {
          <p class="error">Elige una categoría.</p>
        }

        @if (puedeCrearCategoria()) {
          <details class="nueva-categoria">
            <summary>¿No está la categoría? Crear una nueva</summary>
            <label for="categoria-nueva">Nombre de la categoría</label>
            <input id="categoria-nueva" #nuevaCategoria autocomplete="off" />
            <button mat-stroked-button type="button" (click)="crearCategoria(nuevaCategoria)">
              Crear y elegir
            </button>
          </details>
        }

        <label for="unidad">Unidad</label>
        <select id="unidad" formControlName="unidadId">
          <option [ngValue]="null">Elige una unidad</option>
          @for (u of unidades(); track u.id) {
            <option [ngValue]="u.id">{{ u.nombre }} ({{ u.abreviatura }})</option>
          }
        </select>
        @if (visto('unidadId')) {
          <p class="error">Elige una unidad.</p>
        }

        <label for="tarifa">IVA</label>
        <select id="tarifa" formControlName="tarifaIvaId">
          <option [ngValue]="null">Elige la tarifa</option>
          @for (t of tarifas(); track t.id) {
            <option [ngValue]="t.id">{{ t.nombre }}</option>
          }
        </select>
        @if (visto('tarifaIvaId')) {
          <p class="error">Elige la tarifa de IVA.</p>
        }

        <label for="precio">Precio sin IVA</label>
        <input id="precio" formControlName="precio" inputmode="decimal" autocomplete="off" />
        @if (visto('precio')) {
          <p class="error">Escribe un precio válido, con hasta dos decimales.</p>
        } @else if (precioFinal()) {
          <p class="ayuda">Precio al público con IVA: {{ precioFinal() }}</p>
        }

        @if (verCostos()) {
          <label for="costo">Costo</label>
          <input id="costo" formControlName="costo" inputmode="decimal" autocomplete="off" />
          @if (visto('costo')) {
            <p class="error">Escribe un costo válido, con hasta dos decimales.</p>
          }
        }

        <label for="minimo">Stock mínimo (opcional)</label>
        <input id="minimo" formControlName="minimo" inputmode="decimal" autocomplete="off" />
        @if (visto('minimo')) {
          <p class="error">Escribe una cantidad válida, con hasta tres decimales.</p>
        }

        <label class="casilla"
          ><input type="checkbox" formControlName="controlaLotes" /> Controla lotes y
          caducidad</label
        >

        @if (error()) {
          <p class="error" role="alert">{{ error() }}</p>
        }
        <div class="acciones">
          <button mat-flat-button type="submit" [disabled]="guardando()">
            {{ guardando() ? 'Guardando…' : 'Guardar' }}
          </button>
          <a mat-button routerLink="/productos">Cancelar</a>
        </div>
      </form>
      @if (producto(); as p) {
        <app-foto-producto
          [productoId]="p.id!"
          [nombre]="p.nombre ?? ''"
          [fotoClave]="p.fotoClave"
        />
      } @else if (!id()) {
        <p class="ayuda">Guarda el producto para poder agregarle una foto.</p>
      }
    </main>
  `,
})
export class ProductoFormulario implements OnInit {
  /** Parámetro de ruta (`withComponentInputBinding`). */
  readonly id = input<string>();

  private readonly api = inject(Api);
  private readonly router = inject(Router);
  private readonly sesion = inject(Sesion);
  protected readonly verCostos = () => this.sesion.puede('VER_COSTOS_Y_UTILIDAD');

  protected readonly categorias = signal<Categoria[]>([]);
  protected readonly unidades = signal<Unidad[]>([]);
  protected readonly tarifas = signal<Tarifa[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly producto = signal<Producto | null>(null);
  protected readonly puedeCrearCategoria = () => this.sesion.puede('ADMINISTRAR_CATEGORIAS');
  protected readonly guardando = signal(false);
  private version: number | undefined;
  private costoActual: number | undefined;

  private static readonly dinero = (c: { value: string }) =>
    c.value.trim() === '' || Dinero.desdeTexto(c.value) ? null : { dinero: true };
  private static readonly cantidad = (c: { value: string }) =>
    c.value.trim() === '' ? null : Cantidad.desdeTexto(c.value) ? null : { cantidad: true };

  protected readonly form = inject(FormBuilder).nonNullable.group({
    nombre: ['', Validators.required],
    codigo: ['', Validators.required],
    categoriaId: [null as number | null, Validators.required],
    unidadId: [null as number | null, Validators.required],
    tarifaIvaId: [null as number | null, Validators.required],
    precio: ['', [Validators.required, ProductoFormulario.dinero]],
    costo: ['', ProductoFormulario.dinero],
    minimo: ['', ProductoFormulario.cantidad],
    controlaLotes: [false],
  });

  protected visto(campo: string): boolean {
    const c = this.form.get(campo)!;
    return c.invalid && (c.touched || c.dirty);
  }

  protected precioFinal(): string | null {
    const precio = Dinero.desdeTexto(this.form.value.precio ?? '');
    const t = this.tarifas().find((x) => x.id === this.form.value.tarifaIvaId);
    return precio && t ? precio.mas(precio.porcentaje(t.porcentaje ?? 0)).formatear() : null;
  }

  async ngOnInit(): Promise<void> {
    try {
      const [c, u, t] = await Promise.all([
        this.api.invoke(catalogoCategorias, { soloActivas: true }),
        this.api.invoke(catalogoUnidades, { soloActivas: true }),
        this.api.invoke(productosTarifas),
      ]);
      this.categorias.set(c);
      this.unidades.set(u);
      this.tarifas.set(t);
      const id = Number(this.id());
      if (id) {
        const p = await this.api.invoke(productosObtener, { id });
        this.producto.set(p);
        this.version = p.version;
        this.costoActual = p.costo;
        this.form.patchValue({
          nombre: p.nombre,
          codigo: p.codigoPrincipal,
          categoriaId: p.categoriaId,
          unidadId: p.unidadId,
          tarifaIvaId: p.tarifaIvaId,
          precio: p.precioSinIva === undefined ? '' : Dinero.desdeApi(p.precioSinIva).toString(),
          costo: p.costo === undefined ? '' : Dinero.desdeApi(p.costo).toString(),
          minimo: p.stockMinimo ? Cantidad.desdeApi(p.stockMinimo).formatear() : '',
          controlaLotes: p.controlaLotes,
        });
      }
    } catch (e) {
      this.error.set(mensajeDe(e));
    }
  }

  protected async crearCategoria(entrada: HTMLInputElement): Promise<void> {
    const nombre = entrada.value.trim();
    if (!nombre) {
      this.error.set('Escribe el nombre de la categoría.');
      return;
    }
    this.error.set(null);
    try {
      const c = await this.api.invoke(catalogoCrearCategoria, { body: { nombre } });
      this.categorias.update((cs) => [...cs, c]);
      this.form.controls.categoriaId.setValue(c.id ?? null);
      entrada.value = '';
    } catch (e) {
      this.error.set(mensajeDe(e));
    }
  }

  protected async guardar(): Promise<void> {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.guardando()) {
      return;
    }
    const v = this.form.getRawValue();
    const costo = Dinero.desdeTexto(v.costo);
    const minimo = Cantidad.desdeTexto(v.minimo);
    const body = {
      nombre: v.nombre.trim(),
      codigo: v.codigo.trim(),
      categoriaId: v.categoriaId!,
      unidadId: v.unidadId!,
      tarifaIvaId: v.tarifaIvaId!,
      precioSinIva: Dinero.desdeTexto(v.precio)!.aApi(),
      // sin permiso de costos el campo no se muestra: se conserva el que ya tenía
      costo: this.verCostos() ? costo?.aApi() : this.costoActual,
      stockMinimo: minimo?.aApi(),
      controlaLotes: v.controlaLotes ?? false,
      version: this.version,
    };
    this.guardando.set(true);
    this.error.set(null);
    try {
      const id = Number(this.id());
      if (id) {
        await this.api.invoke(productosEditar, { id, body });
      } else {
        await this.api.invoke(productosCrear, { body });
      }
      await this.router.navigateByUrl('/productos');
    } catch (e) {
      this.error.set(this.mensaje(e));
    } finally {
      this.guardando.set(false);
    }
  }

  private mensaje(e: unknown): string {
    if (e instanceof ErrorApi && e.code === 'CONFLICTO') {
      return 'Otra persona modificó este producto. Vuelve a abrirlo para ver los cambios.';
    }
    if (e instanceof ErrorApi && e.code === 'CODIGO_DUPLICADO') {
      return 'Ese código ya lo usa otro producto.';
    }
    return mensajeDe(e);
  }
}
