import { ChangeDetectionStrategy, Component, inject, input, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import {
  inventarioAprobarConteo,
  inventarioCancelarConteo,
  inventarioContar,
  inventarioEnviarConteo,
  inventarioVerConteo,
  productosBuscar,
  productosResolver,
} from '@stockapp/api-client/inventario-negocio/functions';
import { Conteo } from '@stockapp/api-client/inventario-negocio/models/conteo';
import { Producto } from '@stockapp/api-client/inventario-negocio/models/producto';
import { Cantidad } from '../../nucleo/dinero';
import { ErrorApi, mensajeDe } from '../../nucleo/errores';
import { PuedeDirective } from '../../nucleo/puede.directive';
import { horaLocal } from '../historial/fechas';
import { ESTADOS_CONTEO } from './lista';

/** Contar, enviar, aprobar o cancelar un conteo. Aprobar ajusta el stock con las diferencias (FE-54 a FE-56). */
@Component({
  selector: 'app-conteo-detalle',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, MatButton, RouterLink, PuedeDirective],
  template: `
    <main class="pagina">
      <a routerLink="/conteos">← Conteos</a>
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (conteo(); as c) {
        <h1>Conteo {{ c.id }}</h1>
        <p>Corte: {{ hora(c.horaCorte) }} · {{ estado(c.estado) }}</p>
        @if (c.estado === 'ABIERTO') {
          <p class="ayuda">
            Cada vez que escaneas o eliges un producto se suma una unidad. Corrige la cantidad si
            hace falta.
          </p>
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
            <button mat-stroked-button type="submit">Contar</button>
          </form>
          @if (aviso()) {
            <p class="error" role="alert">{{ aviso() }}</p>
          }
          @if (opciones().length > 0) {
            <ul class="resultados" aria-label="Resultados">
              @for (p of opciones(); track p.id) {
                <li>
                  <button type="button" (click)="sumar(p.id!)">{{ p.nombre }}</button>
                </li>
              }
            </ul>
          }
        }
        @if ((c.lineas ?? []).length === 0) {
          <p class="vacio">Todavía no hay nada contado.</p>
        }
        <ul class="lineas" aria-label="Lo contado">
          @for (l of c.lineas; track $index; let i = $index) {
            <li [class.reponer]="l.diferencia">
              <strong
                >{{ l.producto }}
                @if (l.lote) {
                  · lote {{ l.lote }}
                }
              </strong>
              <span>Esperado {{ cantidad(l.esperado) }}</span>
              @if (c.estado === 'ABIERTO') {
                <label [for]="'q' + i">Contado</label>
                <input
                  [id]="'q' + i"
                  inputmode="decimal"
                  [value]="cantidad(l.contado)"
                  (change)="corregir(l.productoId!, l.loteId, $any($event.target).value)"
                />
              } @else {
                <span>Contado {{ cantidad(l.contado) }}</span>
              }
              <span [class.error]="(l.diferencia ?? 0) < 0"
                >Diferencia {{ diferencia(l.diferencia) }}</span
              >
            </li>
          }
        </ul>

        <div class="acciones">
          @if (c.estado === 'ABIERTO') {
            <button mat-flat-button type="button" [disabled]="enviando()" (click)="enviar()">
              Enviar para aprobación
            </button>
          }
          @if (c.estado === 'ENVIADO') {
            <ng-container *puede="'APROBAR_AJUSTES_DE_CONTEO'">
              <button mat-flat-button type="button" [disabled]="enviando()" (click)="aprobar()">
                Aprobar y ajustar el stock
              </button>
            </ng-container>
          }
          @if (c.estado === 'ABIERTO' || c.estado === 'ENVIADO') {
            <button mat-button type="button" [disabled]="enviando()" (click)="cancelar()">
              Cancelar conteo
            </button>
          }
        </div>
        @if (c.estado === 'ENVIADO') {
          <p class="ayuda">
            Aprobar cambia el stock del local para que coincida con lo contado. No se puede
            deshacer.
          </p>
        }
      }
    </main>
  `,
})
export class ConteoDetalle implements OnInit {
  readonly id = input.required<string>();
  private readonly api = inject(Api);
  protected readonly conteo = signal<Conteo | null>(null);
  protected readonly texto = signal('');
  protected readonly opciones = signal<Producto[]>([]);
  protected readonly aviso = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly enviando = signal(false);
  /** Se conserva hasta que la aprobación se registra: reintentar no la duplica. */
  private readonly operacionId = crypto.randomUUID();
  protected hora = horaLocal;
  protected estado = (e: string | undefined) => ESTADOS_CONTEO[e ?? ''] ?? e ?? '';

  protected cantidad(n: number | undefined): string {
    return Cantidad.desdeApi(n).formatear();
  }

  protected diferencia(n: number | undefined): string {
    const c = Cantidad.desdeApi(n);
    return (n ?? 0) > 0 ? `+${c.formatear()}` : c.formatear();
  }

  async ngOnInit(): Promise<void> {
    await this.accion(() => this.api.invoke(inventarioVerConteo, { id: Number(this.id()) }));
  }

  protected async buscar(): Promise<void> {
    const q = this.texto().trim();
    if (!q) {
      return;
    }
    this.aviso.set(null);
    try {
      const r = await this.api.invoke(productosBuscar, { q, tamano: 8 });
      const items = r.items ?? [];
      if (items.length === 1) {
        await this.sumar(items[0].id!);
      } else if (items.length > 1) {
        this.opciones.set(items);
      } else {
        const i = await this.api.invoke(productosResolver, { codigo: q });
        await this.sumar(i.productoId!);
      }
    } catch (e) {
      this.aviso.set(
        e instanceof ErrorApi && e.estado === 404 ? `No encontramos «${q}».` : mensajeDe(e),
      );
    }
  }

  protected async sumar(productoId: number): Promise<void> {
    this.texto.set('');
    this.opciones.set([]);
    await this.accion(() =>
      this.api.invoke(inventarioContar, {
        id: Number(this.id()),
        body: { productoId, cantidad: 1, sumar: true },
      }),
    );
  }

  protected async corregir(
    productoId: number,
    loteId: number | undefined,
    texto: string,
  ): Promise<void> {
    const c = texto.trim() === '0' ? Cantidad.CERO : Cantidad.desdeTexto(texto);
    if (!c) {
      this.error.set('La cantidad contada debe ser cero o mayor, con hasta tres decimales.');
      return;
    }
    await this.accion(() =>
      this.api.invoke(inventarioContar, {
        id: Number(this.id()),
        body: { productoId, loteId, cantidad: c.aApi(), sumar: false },
      }),
    );
  }

  protected enviar(): Promise<void> {
    return this.accion(() => this.api.invoke(inventarioEnviarConteo, { id: Number(this.id()) }));
  }

  protected cancelar(): Promise<void> {
    return this.accion(() => this.api.invoke(inventarioCancelarConteo, { id: Number(this.id()) }));
  }

  protected aprobar(): Promise<void> {
    return this.accion(() =>
      this.api.invoke(inventarioAprobarConteo, {
        id: Number(this.id()),
        body: { operacionId: this.operacionId },
      }),
    );
  }

  private async accion(f: () => Promise<Conteo>): Promise<void> {
    this.enviando.set(true);
    this.error.set(null);
    try {
      this.conteo.set(await f());
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.enviando.set(false);
    }
  }
}
