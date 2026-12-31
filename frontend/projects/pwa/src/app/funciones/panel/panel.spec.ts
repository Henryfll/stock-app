import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { LocalActivo } from '../../nucleo/local-activo';
import { Sesion } from '../../nucleo/sesion';
import { Panel, rangoDe } from './panel';

const pausa = () => new Promise((r) => setTimeout(r));

describe('rangoDe', () => {
  const hoy = new Date(2026, 2, 15, 22, 0);
  it('calcula los períodos con la fecha local', () => {
    expect(rangoDe('hoy', hoy)).toEqual({ desde: '2026-03-15', hasta: '2026-03-15' });
    expect(rangoDe('ayer', hoy)).toEqual({ desde: '2026-03-14', hasta: '2026-03-14' });
    expect(rangoDe('semana', hoy)).toEqual({ desde: '2026-03-09', hasta: '2026-03-15' });
    expect(rangoDe('mes', hoy)).toEqual({ desde: '2026-03-01', hasta: '2026-03-15' });
  });
});

describe('Panel', () => {
  async function abrir(permisos: string[], panel: object) {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
        Api,
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    TestBed.inject(Sesion).yo.set({ cuentaId: 1, nombre: 'Ana', permisos });
    const locales = TestBed.inject(LocalActivo);
    locales.activo.set({ id: 7, nombre: 'Matriz' });
    locales.cargado.set(true);
    const f = TestBed.createComponent(Panel);
    await f.whenStable();
    await pausa();
    const r = http.expectOne((x) => x.url.endsWith('/api/v1/panel'));
    expect(r.request.params.get('localId')).toBe('7');
    r.flush(panel);
    await pausa();
    if (permisos.includes('VER_STOCK')) {
      http
        .expectOne((x) => x.url.endsWith('/lotes/vencimientos'))
        .flush([
          {
            loteId: 1,
            producto: 'Leche',
            lote: 'L1',
            cantidad: 6,
            diasRestantes: 3,
            vencido: false,
          },
          {
            loteId: 2,
            producto: 'Yogur',
            lote: 'L2',
            cantidad: 2,
            diasRestantes: -1,
            vencido: true,
          },
        ]);
      await pausa();
    }
    await f.whenStable();
    return f.nativeElement as HTMLElement;
  }

  it('un dueño ve utilidad, inventario, stock bajo y lotes por vencer', async () => {
    const el = await abrir(['VER_TODAS_LAS_VENTAS', 'VER_COSTOS_Y_UTILIDAD', 'VER_STOCK'], {
      neto: 120.5,
      ventas: 9,
      devuelto: 5,
      anuladas: 1,
      anulado: 3,
      utilidad: 40,
      valorInventario: 1500,
      productosBajoMinimo: 2,
    });
    expect(el.textContent).toContain('$120,50');
    expect(el.textContent).toContain('Utilidad');
    expect(el.textContent).toContain('Valor del inventario');
    expect(el.textContent).toContain('2 productos están bajo el mínimo');
    expect(el.textContent).toContain('vence en 3 días');
    expect(el.textContent).toContain('Vencido');
    expect(el.querySelectorAll('.periodos button').length).toBe(4);
  });

  it('un empleado ve solo lo suyo de hoy, sin utilidad ni selector de período', async () => {
    const el = await abrir(['REGISTRAR_VENTAS'], { neto: 20, ventas: 2, productosBajoMinimo: 0 });
    expect(el.textContent).toContain('$20,00');
    expect(el.textContent).not.toContain('Utilidad');
    expect(el.textContent).not.toContain('Valor del inventario');
    expect(el.querySelector('.periodos')).toBeNull();
    expect(el.textContent).not.toContain('bajo el mínimo');
  });

  it('cambiar de período vuelve a pedir las cifras con las fechas de ese período', async () => {
    const el = await abrir(['VER_TODAS_LAS_VENTAS'], { neto: 1, ventas: 1 });
    const http = TestBed.inject(HttpTestingController);
    [...el.querySelectorAll<HTMLButtonElement>('.periodos button')]
      .find((b) => b.textContent?.trim() === 'Este mes')!
      .click();
    TestBed.tick();
    await pausa();
    const r = http.expectOne((x) => x.url.endsWith('/api/v1/panel'));
    expect(r.request.params.get('desde')).toMatch(/-01$/);
    r.flush({ neto: 50, ventas: 5 });
  });
});
