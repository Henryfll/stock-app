import {
  ChangeDetectionStrategy,
  Component,
  HostListener,
  inject,
  OnInit,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton, MatIconButton } from '@angular/material/button';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import {
  catalogoFormasDePago,
  productosBuscar,
  productosResolver,
  ventasClientes,
  ventasRegistrar,
} from '@stockapp/api-client/inventario-negocio/functions';
import { FormaPago } from '@stockapp/api-client/inventario-negocio/models/forma-pago';
import { Cliente } from '@stockapp/api-client/inventario-negocio/models/cliente';
import { Producto } from '@stockapp/api-client/inventario-negocio/models/producto';
import { Cantidad, Dinero } from '../../nucleo/dinero';
import { ErrorApi, mensajeDe } from '../../nucleo/errores';
import { LocalActivo } from '../../nucleo/local-activo';
import { Sesion } from '../../nucleo/sesion';
import { Carrito, LineaCarrito, totalesDeLinea } from './carrito';
import { LectorExterno } from './lector-externo';

/** Registrar una venta (FE-20 a FE-28): buscar o escanear, ajustar cantidades y descuentos, elegir cómo paga y cobrar. */
@Component({
  selector: 'app-venta',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton, MatIconButton],
  template: `
    <main class="venta">
      <h1>Nueva venta</h1>
      @if (locales.activo(); as local) {
        <p class="local">
          Vendes en <strong>{{ local.nombre }}</strong>
        </p>
      } @else if (locales.cargado()) {
        <p class="error" role="alert">No tienes un local asignado para vender.</p>
      }

      @if (registrada(); as r) {
        <p class="exito" role="status">Venta {{ r.numero }} registrada por {{ r.total }}.</p>
      }

      <form class="busqueda" (submit)="$event.preventDefault(); buscarOEscanear()">
        <label for="busqueda">Producto o código de barras</label>
        <input
          id="busqueda"
          name="busqueda"
          type="search"
          autocomplete="off"
          enterkeyhint="search"
          [ngModel]="texto()"
          (ngModelChange)="texto.set($event)"
        />
        <button mat-flat-button type="submit">Buscar</button>
      </form>

      @if (aviso()) {
        <p class="error" role="alert">{{ aviso() }}</p>
      }

      @if (resultados().length > 0) {
        <ul class="resultados" aria-label="Resultados">
          @for (p of resultados(); track p.id) {
            <li>
              <button type="button" (click)="agregarProducto(p)">
                <span>{{ p.nombre }}</span>
                <span>{{ precio(p.precioFinal) }}</span>
              </button>
            </li>
          }
        </ul>
      }

      @if (carrito.vacio()) {
        <p class="vacio">Busca o escanea un producto para empezar.</p>
      } @else {
        <ul class="lineas" aria-label="Productos de la venta">
          @for (l of carrito.lineas(); track l.clave) {
            <li [class.con-problema]="l.problema">
              <div class="nombre">
                <strong>{{ l.nombre }}</strong>
                @if (l.presentacion) {
                  <span> · {{ l.presentacion }}</span>
                }
                <span class="total">{{ totalDe(l) }}</span>
              </div>
              <div class="cantidad">
                <button
                  mat-icon-button
                  type="button"
                  [attr.aria-label]="'Quitar uno de ' + l.nombre"
                  (click)="carrito.restar(l.clave)"
                >
                  −
                </button>
                <input
                  type="text"
                  inputmode="decimal"
                  [attr.aria-label]="'Cantidad de ' + l.nombre"
                  [value]="l.cantidad.formatear()"
                  (change)="cambiarCantidad(l, $any($event.target).value)"
                />
                <button
                  mat-icon-button
                  type="button"
                  [attr.aria-label]="'Agregar uno de ' + l.nombre"
                  (click)="sumar(l)"
                >
                  +
                </button>
                <button mat-button type="button" (click)="carrito.quitar(l.clave)">Quitar</button>
              </div>
              <div class="descuento">
                <select
                  [attr.aria-label]="'Tipo de descuento de ' + l.nombre"
                  [value]="l.descuentoTipo ?? ''"
                  (change)="tipoDescuento(l, $any($event.target).value)"
                >
                  <option value="">Sin descuento</option>
                  <option value="PORCENTAJE">Descuento %</option>
                  <option value="MONTO">Descuento $</option>
                </select>
                @if (l.descuentoTipo) {
                  <input
                    type="text"
                    inputmode="decimal"
                    [attr.aria-label]="'Valor del descuento de ' + l.nombre"
                    [value]="l.descuentoValor"
                    (input)="carrito.descuento(l.clave, l.descuentoTipo, $any($event.target).value)"
                  />
                }
              </div>
              @if (l.problema) {
                <p class="error" role="alert">{{ l.problema }}</p>
              }
            </li>
          }
        </ul>

        <dl class="totales">
          <div>
            <dt>Subtotal</dt>
            <dd>{{ carrito.totales().subtotal.formatear() }}</dd>
          </div>
          @if (!carrito.totales().descuento.esCero()) {
            <div>
              <dt>Descuento</dt>
              <dd>−{{ carrito.totales().descuento.formatear() }}</dd>
            </div>
          }
          <div>
            <dt>IVA</dt>
            <dd>{{ carrito.totales().iva.formatear() }}</dd>
          </div>
          <div class="grande">
            <dt>Total</dt>
            <dd>{{ carrito.totales().total.formatear() }}</dd>
          </div>
        </dl>

        @if (puedeElegirCliente()) {
          <section class="cliente" aria-label="Cliente">
            @if (carrito.cliente(); as c) {
              <p>
                Cliente: <strong>{{ c.nombre }}</strong>
                <button mat-button type="button" (click)="carrito.cliente.set(null)">Quitar</button>
              </p>
            } @else {
              <p>Consumidor final</p>
              <label for="buscar-cliente">Buscar cliente por nombre o identificación</label>
              <input
                id="buscar-cliente"
                name="buscar-cliente"
                type="search"
                autocomplete="off"
                [ngModel]="textoCliente()"
                (ngModelChange)="buscarCliente($event)"
              />
              @if (clientes().length > 0) {
                <ul class="resultados" aria-label="Clientes encontrados">
                  @for (c of clientes(); track c.id) {
                    <li>
                      <button type="button" (click)="elegirCliente(c)">
                        {{ c.nombre }}
                        @if (c.identificacion) {
                          · {{ c.identificacion }}
                        }
                      </button>
                    </li>
                  }
                </ul>
              } @else if (sinClientes()) {
                <p class="ayuda">No encontramos clientes con ese dato.</p>
              }
            }
          </section>
        }

        <label for="forma-pago">Forma de pago</label>
        <select
          id="forma-pago"
          [ngModel]="formaPagoId()"
          (ngModelChange)="formaPagoId.set(+$event)"
        >
          @for (f of formas(); track f.id) {
            <option [value]="f.id">{{ f.nombre }}</option>
          }
        </select>

        @if (error()) {
          <p class="error" role="alert">{{ error() }}</p>
        }

        @if (precioBajoCosto()) {
          <div class="confirmacion" role="alertdialog" aria-labelledby="titulo-costo">
            <p id="titulo-costo">{{ precioBajoCosto() }}</p>
            <button mat-flat-button type="button" (click)="cobrar(true)">
              Vender de todos modos
            </button>
            <button mat-button type="button" (click)="precioBajoCosto.set(null)">
              Revisar precios
            </button>
          </div>
        }

        <div class="acciones">
          <button
            mat-flat-button
            type="button"
            [disabled]="enviando() || !carrito.valido() || !locales.activo() || !formaPagoId()"
            (click)="cobrar(false)"
          >
            {{ enviando() ? 'Registrando…' : 'Cobrar ' + carrito.totales().total.formatear() }}
          </button>
          <button mat-button type="button" [disabled]="enviando()" (click)="descartar()">
            Descartar venta
          </button>
        </div>
      }
    </main>
  `,
})
export class Venta implements OnInit {
  protected readonly carrito = inject(Carrito);
  protected readonly locales = inject(LocalActivo);
  private readonly api = inject(Api);
  private readonly sesion = inject(Sesion);
  protected readonly puedeElegirCliente = () => this.sesion.puede('GESTIONAR_CLIENTES');

  protected readonly texto = signal('');
  protected readonly resultados = signal<Producto[]>([]);
  protected readonly aviso = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly precioBajoCosto = signal<string | null>(null);
  protected readonly enviando = signal(false);
  protected readonly formas = signal<FormaPago[]>([]);
  protected readonly formaPagoId = signal<number>(0);
  protected readonly textoCliente = signal('');
  protected readonly clientes = signal<Cliente[]>([]);
  protected readonly sinClientes = signal(false);
  private temporizador: ReturnType<typeof setTimeout> | undefined;
  protected readonly registrada = signal<{ numero: number; total: string } | null>(null);

  private readonly lector = new LectorExterno((codigo) => void this.resolverCodigo(codigo));

  async ngOnInit(): Promise<void> {
    try {
      if (!this.locales.cargado()) {
        await this.locales.cargar();
      }
      const formas = await this.api.invoke(catalogoFormasDePago);
      this.formas.set(formas);
      this.formaPagoId.set(formas[0]?.id ?? 0);
    } catch (e) {
      this.error.set(mensajeDe(e));
    }
  }

  /** Un lector USB o Bluetooth escribe como teclado: se detecta por la velocidad y no hace falta enfocar nada. */
  @HostListener('document:keydown', ['$event'])
  protected alTeclear(e: KeyboardEvent): void {
    const campo = e.target instanceof HTMLInputElement && e.target.id === 'busqueda';
    if (!campo && this.lector.tecla(e.key, e.timeStamp)) {
      e.preventDefault();
    } else if (campo) {
      this.lector.tecla(e.key, e.timeStamp);
    }
  }

  /** Busca mientras se escribe, esperando una pausa para no pedir una vez por letra. */
  protected buscarCliente(q: string): void {
    this.textoCliente.set(q);
    clearTimeout(this.temporizador);
    this.sinClientes.set(false);
    if (q.trim().length < 2) {
      this.clientes.set([]);
      return;
    }
    this.temporizador = setTimeout(async () => {
      try {
        const r = await this.api.invoke(ventasClientes, {
          q: q.trim(),
          soloActivos: true,
          tamano: 6,
        });
        this.clientes.set(r.items ?? []);
        this.sinClientes.set((r.items ?? []).length === 0);
      } catch (e) {
        this.error.set(mensajeDe(e));
      }
    }, 250);
  }

  protected elegirCliente(c: Cliente): void {
    this.carrito.cliente.set({ id: c.id!, nombre: c.nombre ?? '' });
    this.textoCliente.set('');
    this.clientes.set([]);
  }

  protected precio(n: number | undefined): string {
    return Dinero.desdeApi(n).formatear();
  }

  protected totalDe(l: LineaCarrito): string {
    return totalesDeLinea(l).total.formatear();
  }

  protected async buscarOEscanear(): Promise<void> {
    const q = this.texto().trim();
    if (!q) {
      return;
    }
    this.aviso.set(null);
    this.registrada.set(null);
    try {
      const pagina = await this.api.invoke(productosBuscar, { q, tamano: 8 });
      const items = pagina.items ?? [];
      if (items.length === 1) {
        this.agregarProducto(items[0]);
      } else if (items.length === 0) {
        // puede ser un código de barras de una presentación
        await this.resolverCodigo(q);
      } else {
        this.resultados.set(items);
      }
    } catch (e) {
      this.aviso.set(mensajeDe(e));
    }
  }

  protected async resolverCodigo(codigo: string): Promise<void> {
    this.aviso.set(null);
    try {
      const i = await this.api.invoke(productosResolver, { codigo });
      this.carrito.agregar({
        productoId: i.productoId!,
        presentacionId: i.presentacionId ?? null,
        nombre: i.nombre ?? '',
        presentacion: i.presentacion ?? null,
        precioSinIva: Dinero.desdeApi(i.precioSinIva),
        tarifaPorcentaje: i.tarifaIvaPorcentaje ?? 0,
      });
      this.texto.set('');
      this.resultados.set([]);
    } catch (e) {
      this.aviso.set(
        e instanceof ErrorApi && e.estado === 404 ? `No encontramos «${codigo}».` : mensajeDe(e),
      );
    }
  }

  protected agregarProducto(p: Producto): void {
    this.carrito.agregar({
      productoId: p.id!,
      presentacionId: null,
      nombre: p.nombre ?? '',
      presentacion: null,
      precioSinIva: Dinero.desdeApi(p.precioSinIva),
      tarifaPorcentaje: p.tarifaIvaPorcentaje ?? 0,
    });
    this.texto.set('');
    this.resultados.set([]);
  }

  protected sumar(l: LineaCarrito): void {
    this.carrito.cambiarCantidad(l.clave, l.cantidad.mas(Cantidad.desdeApi(1)));
  }

  protected cambiarCantidad(l: LineaCarrito, texto: string): void {
    const c = Cantidad.desdeTexto(texto);
    if (c) {
      this.carrito.cambiarCantidad(l.clave, c);
    } else {
      this.aviso.set('La cantidad debe ser mayor que cero, con hasta tres decimales.');
    }
  }

  protected tipoDescuento(l: LineaCarrito, tipo: string): void {
    this.carrito.descuento(l.clave, tipo === '' ? null : (tipo as 'PORCENTAJE' | 'MONTO'), '');
  }

  protected descartar(): void {
    this.carrito.vaciar();
    this.error.set(null);
    this.precioBajoCosto.set(null);
  }

  protected async cobrar(confirmaPrecioBajoCosto: boolean): Promise<void> {
    const local = this.locales.activo();
    if (!local || this.enviando()) {
      return;
    }
    this.enviando.set(true);
    this.error.set(null);
    this.precioBajoCosto.set(null);
    const total = this.carrito.totales().total.formatear();
    try {
      const venta = await this.api.invoke(ventasRegistrar, {
        body: {
          operacionId: this.carrito.operacionId(),
          localId: local.id,
          formaPagoId: this.formaPagoId(),
          clienteId: this.carrito.cliente()?.id,
          confirmaPrecioBajoCosto,
          lineas: this.carrito.lineas().map((l) => ({
            productoId: l.productoId,
            presentacionId: l.presentacionId ?? undefined,
            cantidad: l.cantidad.aApi(),
            descuentoTipo: l.descuentoTipo ?? undefined,
            descuento: l.descuentoTipo ? Number(l.descuentoValor.replace(',', '.')) : undefined,
          })),
        },
      });
      this.registrada.set({ numero: venta.numero ?? 0, total });
      this.carrito.vaciar();
    } catch (e) {
      this.alFallar(e);
    } finally {
      this.enviando.set(false);
    }
  }

  private alFallar(e: unknown): void {
    if (e instanceof ErrorApi && e.code === 'STOCK_INSUFICIENTE') {
      const id = Number(e.datos['productoId']);
      const hay = e.datos['disponible'];
      const texto =
        hay !== undefined
          ? `Solo hay ${Cantidad.desdeApi(hay as number).formatear()} en este local.`
          : mensajeDe(e);
      this.carrito.marcarProblema(id, texto);
      this.error.set('Revisa las cantidades marcadas: no hay stock suficiente.');
    } else if (e instanceof ErrorApi && e.code === 'PRECIO_BAJO_COSTO') {
      this.precioBajoCosto.set(e.message || 'Algún producto se vende por debajo de su costo.');
    } else {
      // el identificador de la operación se conserva: reintentar no duplica la venta
      this.error.set(mensajeDe(e));
    }
  }
}
