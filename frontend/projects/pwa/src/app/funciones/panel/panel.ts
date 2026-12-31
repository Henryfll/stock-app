import { ChangeDetectionStrategy, Component, effect, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import {
  inventarioVencimientos,
  ventasPanel,
} from '@stockapp/api-client/inventario-negocio/functions';
import { Panel as DatosPanel } from '@stockapp/api-client/inventario-negocio/models/panel';
import { Vencimiento } from '@stockapp/api-client/inventario-negocio/models/vencimiento';
import { Cantidad, Dinero } from '../../nucleo/dinero';
import { mensajeDe } from '../../nucleo/errores';
import { LocalActivo } from '../../nucleo/local-activo';
import { Sesion } from '../../nucleo/sesion';
import { fechaLocal, sumarDias } from '../historial/fechas';

type Periodo = 'hoy' | 'ayer' | 'semana' | 'mes';

const PERIODOS: { id: Periodo; texto: string }[] = [
  { id: 'hoy', texto: 'Hoy' },
  { id: 'ayer', texto: 'Ayer' },
  { id: 'semana', texto: 'Últimos 7 días' },
  { id: 'mes', texto: 'Este mes' },
];

export function rangoDe(periodo: Periodo, hoy: Date): { desde: string; hasta: string } {
  switch (periodo) {
    case 'ayer':
      return { desde: fechaLocal(sumarDias(hoy, -1)), hasta: fechaLocal(sumarDias(hoy, -1)) };
    case 'semana':
      return { desde: fechaLocal(sumarDias(hoy, -6)), hasta: fechaLocal(hoy) };
    case 'mes':
      return {
        desde: fechaLocal(new Date(hoy.getFullYear(), hoy.getMonth(), 1)),
        hasta: fechaLocal(hoy),
      };
    default:
      return { desde: fechaLocal(hoy), hasta: fechaLocal(hoy) };
  }
}

/** Resumen del negocio (FE-60 a FE-62): ventas, utilidad, stock bajo y lotes por vencer. Lo que no se puede ver, no se muestra. */
@Component({
  selector: 'app-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    <main class="pagina">
      <h1>Hola, {{ sesion.yo()?.nombre }}</h1>
      @if (locales.activo(); as l) {
        <p class="local">
          Local: <strong>{{ l.nombre }}</strong>
        </p>
      }
      @if (verPeriodos()) {
        <div class="periodos" role="group" aria-label="Período">
          @for (p of periodos; track p.id) {
            <button type="button" [attr.aria-pressed]="periodo() === p.id" (click)="elegir(p.id)">
              {{ p.texto }}
            </button>
          }
        </div>
      } @else {
        <p>Tus ventas de hoy</p>
      }
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
      @if (panel(); as p) {
        <dl class="cifras">
          <div>
            <dt>Vendido (neto)</dt>
            <dd>{{ dinero(p.neto) }}</dd>
          </div>
          <div>
            <dt>Ventas</dt>
            <dd>{{ p.ventas }}</dd>
          </div>
          @if (p.devuelto) {
            <div>
              <dt>Devuelto</dt>
              <dd>{{ dinero(p.devuelto) }}</dd>
            </div>
          }
          @if (p.anuladas) {
            <div>
              <dt>Anuladas</dt>
              <dd>{{ p.anuladas }} ({{ dinero(p.anulado) }})</dd>
            </div>
          }
          @if (p.utilidad !== undefined && p.utilidad !== null) {
            <div>
              <dt>Utilidad</dt>
              <dd>{{ dinero(p.utilidad) }}</dd>
            </div>
          }
          @if (p.valorInventario !== undefined && p.valorInventario !== null) {
            <div>
              <dt>Valor del inventario</dt>
              <dd>{{ dinero(p.valorInventario) }}</dd>
            </div>
          }
        </dl>
        @if (p.productosBajoMinimo) {
          <p class="aviso">
            <a routerLink="/stock"
              >{{ p.productosBajoMinimo }}
              {{ p.productosBajoMinimo === 1 ? 'producto está' : 'productos están' }} bajo el
              mínimo</a
            >
          </p>
        }
      }
      @if (vencimientos().length > 0) {
        <h2>Lotes por vencer</h2>
        <ul class="tabla" aria-label="Lotes por vencer">
          @for (v of vencimientos(); track v.loteId) {
            <li [class.anulada]="v.vencido">
              <strong>{{ v.producto }}</strong>
              <span>
                Lote {{ v.lote }} · {{ cantidad(v.cantidad) }} ·
                @if (v.vencido) {
                  <em class="etiqueta">Vencido</em>
                } @else {
                  vence en {{ v.diasRestantes }} {{ v.diasRestantes === 1 ? 'día' : 'días' }}
                }
              </span>
            </li>
          }
        </ul>
      }
    </main>
  `,
})
export class Panel {
  protected readonly sesion = inject(Sesion);
  protected readonly locales = inject(LocalActivo);
  private readonly api = inject(Api);

  protected readonly periodos = PERIODOS;
  protected readonly periodo = signal<Periodo>('hoy');
  protected readonly panel = signal<DatosPanel | null>(null);
  protected readonly vencimientos = signal<Vencimiento[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly verPeriodos = () => this.sesion.puede('VER_TODAS_LAS_VENTAS');

  constructor() {
    if (!this.locales.cargado()) {
      void this.locales.cargar().catch((e) => this.error.set(mensajeDe(e)));
    }
    effect(() => {
      // al cambiar de local o de período se vuelve a leer
      this.locales.activo();
      this.periodo();
      void this.cargar();
    });
  }

  protected dinero(n: number | undefined): string {
    return Dinero.desdeApi(n).formatear();
  }

  protected cantidad(n: number | undefined): string {
    return Cantidad.desdeApi(n).formatear();
  }

  protected elegir(p: Periodo): void {
    this.periodo.set(p);
  }

  private async cargar(): Promise<void> {
    if (!this.locales.cargado()) {
      return;
    }
    const localId = this.locales.activo()?.id;
    const { desde, hasta } = rangoDe(this.periodo(), new Date());
    this.error.set(null);
    try {
      this.panel.set(await this.api.invoke(ventasPanel, { localId, desde, hasta }));
    } catch (e) {
      this.error.set(mensajeDe(e));
    }
    if (this.sesion.puede('VER_STOCK')) {
      try {
        this.vencimientos.set(await this.api.invoke(inventarioVencimientos, { localId, dias: 30 }));
      } catch {
        // los lotes por vencer son un extra: si fallan, el resto del panel sigue sirviendo
        this.vencimientos.set([]);
      }
    }
  }
}
