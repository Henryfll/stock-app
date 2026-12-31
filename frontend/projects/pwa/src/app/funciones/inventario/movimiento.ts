import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  OnInit,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import {
  inventarioBaja,
  inventarioEntrada,
  inventarioTransferencia,
  productosBuscar,
  productosResolver,
} from '@stockapp/api-client/inventario-negocio/functions';
import { Producto } from '@stockapp/api-client/inventario-negocio/models/producto';
import { Cantidad, Dinero } from '../../nucleo/dinero';
import { ErrorApi, mensajeDe } from '../../nucleo/errores';
import { LocalActivo } from '../../nucleo/local-activo';

interface Linea {
  productoId: number;
  nombre: string;
  controlaLotes: boolean;
  cantidad: string;
  costo: string;
  lote: string;
  caducidad: string;
  problema?: string;
}

/** Entrada de mercadería (compra o reposición) y baja por pérdida o daño (FE-50 y FE-52). */
@Component({
  selector: 'app-movimiento',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton],
  template: `
    <main class="pagina">
      <h1>{{ titulo() }}</h1>
      @if (locales.activo(); as l) {
        <p class="local">
          Local: <strong>{{ l.nombre }}</strong>
        </p>
      }
      @if (hecho()) {
        <p class="exito" role="status">{{ hecho() }}</p>
      }

      <form class="busqueda" (submit)="$event.preventDefault(); buscar()">
        <label for="busqueda">Producto o código de barras</label>
        <input
          id="busqueda"
          name="busqueda"
          type="search"
          autocomplete="off"
          [ngModel]="texto()"
          (ngModelChange)="texto.set($event)"
        />
        <button mat-stroked-button type="submit">Agregar</button>
      </form>
      @if (aviso()) {
        <p class="error" role="alert">{{ aviso() }}</p>
      }
      @if (opciones().length > 0) {
        <ul class="resultados" aria-label="Resultados">
          @for (p of opciones(); track p.id) {
            <li>
              <button type="button" (click)="agregar(p.id!, p.nombre ?? '', !!p.controlaLotes)">
                {{ p.nombre }}
              </button>
            </li>
          }
        </ul>
      }

      @if (esEntrada()) {
        <label for="proveedor">Proveedor (opcional)</label>
        <input
          id="proveedor"
          name="proveedor"
          autocomplete="off"
          [ngModel]="proveedor()"
          (ngModelChange)="proveedor.set($event)"
        />
      } @else if (esTransferencia()) {
        <label for="destino">Local de destino</label>
        <select
          id="destino"
          [ngModel]="destinoId()"
          (ngModelChange)="destinoId.set($event)"
          name="destino"
        >
          <option [ngValue]="null">Elige el local</option>
          @for (l of otrosLocales(); track l.id) {
            <option [ngValue]="l.id">{{ l.nombre }}</option>
          }
        </select>
      } @else {
        <label for="motivo">Motivo</label>
        <input
          id="motivo"
          name="motivo"
          autocomplete="off"
          placeholder="Vencido, dañado, perdido…"
          [ngModel]="motivo()"
          (ngModelChange)="motivo.set($event)"
        />
      }

      @if (lineas().length === 0) {
        <p class="vacio">Agrega los productos del movimiento.</p>
      } @else {
        <ul class="lineas" aria-label="Productos del movimiento">
          @for (l of lineas(); track l.productoId; let i = $index) {
            <li [class.con-problema]="l.problema">
              <strong>{{ l.nombre }}</strong>
              <label [for]="'c' + i">Cantidad</label>
              <input
                [id]="'c' + i"
                inputmode="decimal"
                [value]="l.cantidad"
                (input)="cambiar(i, 'cantidad', $any($event.target).value)"
              />
              @if (esEntrada()) {
                <label [for]="'k' + i">Costo por unidad (opcional)</label>
                <input
                  [id]="'k' + i"
                  inputmode="decimal"
                  [value]="l.costo"
                  (input)="cambiar(i, 'costo', $any($event.target).value)"
                />
                @if (l.controlaLotes) {
                  <label [for]="'l' + i">Lote</label>
                  <input
                    [id]="'l' + i"
                    [value]="l.lote"
                    (input)="cambiar(i, 'lote', $any($event.target).value)"
                  />
                  <label [for]="'f' + i">Caducidad</label>
                  <input
                    [id]="'f' + i"
                    type="date"
                    [value]="l.caducidad"
                    (input)="cambiar(i, 'caducidad', $any($event.target).value)"
                  />
                }
              }
              @if (l.problema) {
                <p class="error" role="alert">{{ l.problema }}</p>
              }
              <button mat-button type="button" (click)="quitar(i)">Quitar</button>
            </li>
          }
        </ul>
        @if (error()) {
          <p class="error" role="alert">{{ error() }}</p>
        }
        <button
          mat-flat-button
          type="button"
          [disabled]="enviando() || !locales.activo()"
          (click)="registrar()"
        >
          {{ enviando() ? 'Registrando…' : titulo() }}
        </button>
      }
    </main>
  `,
})
export class Movimiento implements OnInit {
  /** Dato de ruta: `entrada` o `baja`. */
  readonly tipo = input<'entrada' | 'baja' | 'transferencia'>('entrada');
  protected readonly esEntrada = computed(() => this.tipo() === 'entrada');
  protected readonly esTransferencia = computed(() => this.tipo() === 'transferencia');
  protected readonly titulo = computed(
    () =>
      ({
        entrada: 'Registrar entrada',
        baja: 'Dar de baja',
        transferencia: 'Transferir a otro local',
      })[this.tipo()],
  );
  protected readonly destinoId = signal<number | null>(null);
  protected readonly otrosLocales = computed(() =>
    this.locales.locales().filter((l) => l.id !== this.locales.activo()?.id),
  );

  private readonly api = inject(Api);
  protected readonly locales = inject(LocalActivo);

  protected readonly texto = signal('');
  protected readonly proveedor = signal('');
  protected readonly motivo = signal('');
  protected readonly lineas = signal<Linea[]>([]);
  protected readonly opciones = signal<Producto[]>([]);
  protected readonly aviso = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly hecho = signal<string | null>(null);
  protected readonly enviando = signal(false);
  /** Se conserva hasta que el movimiento se registra: reintentar no lo duplica. */
  private operacionId = crypto.randomUUID();

  async ngOnInit(): Promise<void> {
    if (!this.locales.cargado()) {
      try {
        await this.locales.cargar();
      } catch (e) {
        this.error.set(mensajeDe(e));
      }
    }
  }

  protected async buscar(): Promise<void> {
    const q = this.texto().trim();
    if (!q) {
      return;
    }
    this.aviso.set(null);
    this.hecho.set(null);
    try {
      const r = await this.api.invoke(productosBuscar, { q, tamano: 8 });
      const items = r.items ?? [];
      if (items.length === 1) {
        this.agregar(items[0].id!, items[0].nombre ?? '', !!items[0].controlaLotes);
      } else if (items.length > 1) {
        this.opciones.set(items);
      } else {
        const i = await this.api.invoke(productosResolver, { codigo: q });
        this.agregar(i.productoId!, i.nombre ?? '', !!i.controlaLotes);
      }
    } catch (e) {
      this.aviso.set(
        e instanceof ErrorApi && e.estado === 404 ? `No encontramos «${q}».` : mensajeDe(e),
      );
    }
  }

  protected agregar(productoId: number, nombre: string, controlaLotes: boolean): void {
    this.lineas.update((ls) =>
      ls.some((l) => l.productoId === productoId)
        ? ls
        : [
            ...ls,
            {
              productoId,
              nombre,
              controlaLotes,
              cantidad: '1',
              costo: '',
              lote: '',
              caducidad: '',
            },
          ],
    );
    this.texto.set('');
    this.opciones.set([]);
  }

  protected cambiar(
    i: number,
    campo: 'cantidad' | 'costo' | 'lote' | 'caducidad',
    valor: string,
  ): void {
    this.lineas.update((ls) =>
      ls.map((l, j) => (j === i ? { ...l, [campo]: valor, problema: undefined } : l)),
    );
  }

  protected quitar(i: number): void {
    this.lineas.update((ls) => ls.filter((_, j) => j !== i));
  }

  /** Marca cada línea con su problema; devuelve si todo está bien. */
  private validar(): boolean {
    let ok = true;
    if (this.esTransferencia() && !this.destinoId()) {
      this.error.set('Elige el local de destino.');
      ok = false;
    }
    if (this.tipo() === 'baja' && this.motivo().trim() === '') {
      this.error.set('Escribe el motivo de la baja.');
      ok = false;
    }
    this.lineas.update((ls) =>
      ls.map((l) => {
        let problema: string | undefined;
        if (!Cantidad.desdeTexto(l.cantidad)) {
          problema = 'La cantidad debe ser mayor que cero, con hasta tres decimales.';
        } else if (this.esEntrada() && l.costo.trim() !== '' && !Dinero.desdeTexto(l.costo)) {
          problema = 'El costo debe tener hasta dos decimales.';
        } else if (
          this.esEntrada() &&
          l.controlaLotes &&
          (l.lote.trim() === '' || l.caducidad === '')
        ) {
          problema = 'Este producto controla lotes: escribe el lote y la caducidad.';
        }
        ok = ok && !problema;
        return { ...l, problema };
      }),
    );
    return ok;
  }

  protected async registrar(): Promise<void> {
    const local = this.locales.activo();
    this.error.set(null);
    this.hecho.set(null);
    if (!local?.id || this.enviando() || !this.validar()) {
      return;
    }
    const ls = this.lineas();
    this.enviando.set(true);
    try {
      if (this.esEntrada()) {
        await this.api.invoke(inventarioEntrada, {
          body: {
            operacionId: this.operacionId,
            localId: local.id,
            proveedor: this.proveedor().trim() || undefined,
            lineas: ls.map((l) => ({
              productoId: l.productoId,
              cantidad: Cantidad.desdeTexto(l.cantidad)!.aApi(),
              costo: l.costo.trim() ? Dinero.desdeTexto(l.costo)!.aApi() : undefined,
              lote: l.lote.trim() || undefined,
              caducidad: l.caducidad || undefined,
            })),
          },
        });
      } else if (this.esTransferencia()) {
        await this.api.invoke(inventarioTransferencia, {
          body: {
            operacionId: this.operacionId,
            origenId: local.id,
            destinoId: this.destinoId()!,
            lineas: ls.map((l) => ({
              productoId: l.productoId,
              cantidad: Cantidad.desdeTexto(l.cantidad)!.aApi(),
            })),
          },
        });
      } else {
        await this.api.invoke(inventarioBaja, {
          body: {
            operacionId: this.operacionId,
            localId: local.id,
            motivo: this.motivo().trim(),
            lineas: ls.map((l) => ({
              productoId: l.productoId,
              cantidad: Cantidad.desdeTexto(l.cantidad)!.aApi(),
            })),
          },
        });
      }
      this.hecho.set(
        this.esEntrada()
          ? 'Entrada registrada.'
          : this.esTransferencia()
            ? 'Transferencia registrada.'
            : 'Baja registrada.',
      );
      this.destinoId.set(null);
      this.lineas.set([]);
      this.proveedor.set('');
      this.motivo.set('');
      this.operacionId = crypto.randomUUID();
    } catch (e) {
      if (e instanceof ErrorApi && e.code === 'STOCK_INSUFICIENTE') {
        const id = Number(e.datos['productoId']);
        const hay = Cantidad.desdeApi(e.datos['disponible'] as number).formatear();
        this.lineas.update((xs) =>
          xs.map((l) =>
            l.productoId === id ? { ...l, problema: `Solo hay ${hay} en este local.` } : l,
          ),
        );
        this.error.set('Revisa las cantidades marcadas: no hay stock suficiente.');
      } else {
        this.error.set(mensajeDe(e));
      }
    } finally {
      this.enviando.set(false);
    }
  }
}
