import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { beforeEach, describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { LocalActivo } from '../../nucleo/local-activo';
import { Sesion } from '../../nucleo/sesion';
import { VentaDetalle } from './detalle';
import { fechaLocal } from './fechas';
import { Historial } from './lista';

const pausa = () => new Promise((r) => setTimeout(r));

function preparar(permisos: string[]) {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
      provideHttpClientTesting(),
      Api,
    ],
  });
  TestBed.inject(Sesion).yo.set({ cuentaId: 1, permisos });
  const locales = TestBed.inject(LocalActivo);
  locales.activo.set({ id: 7, nombre: 'Matriz' });
  locales.cargado.set(true);
  return TestBed.inject(HttpTestingController);
}

describe('fechaLocal', () => {
  it('usa la fecha del dispositivo, no la de UTC', () => {
    expect(fechaLocal(new Date(2026, 0, 5, 23, 30))).toBe('2026-01-05');
  });
});

describe('Historial', () => {
  beforeEach(() => TestBed.resetTestingModule());

  it('pide las ventas de hoy en el local activo, marca las anuladas y pagina por cursor', async () => {
    const http = preparar(['REGISTRAR_VENTAS']);
    const f = TestBed.createComponent(Historial);
    await f.whenStable();
    await pausa();
    const r = http.expectOne((x) => x.url.endsWith('/api/v1/ventas'));
    expect(r.request.params.get('localId')).toBe('7');
    expect(r.request.params.get('desde')).toBe(fechaLocal());
    r.flush({
      items: [
        { id: 1, numero: 10, total: 11.5, formaPago: 'Efectivo', fecha: '2026-01-05T15:00:00Z' },
        {
          id: 2,
          numero: 11,
          total: 5,
          formaPago: 'Efectivo',
          anulada: true,
          fecha: '2026-01-05T16:00:00Z',
        },
      ],
      siguiente: 2,
    });
    await pausa();
    await f.whenStable();
    const el: HTMLElement = f.nativeElement;
    expect(el.textContent).toContain('N.º 10 · $11,50');
    expect(el.querySelectorAll('.anulada').length).toBe(1);
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Ver más'))!.click();
    await pausa();
    const mas = http.expectOne((x) => x.url.endsWith('/api/v1/ventas'));
    expect(mas.request.params.get('cursor')).toBe('2');
    mas.flush({ items: [{ id: 0, numero: 9, total: 1 }] });
    await pausa();
    await f.whenStable();
    expect(el.querySelectorAll('ul.tabla li').length).toBe(3);
    expect(el.textContent).not.toContain('Ver más');
  });
});

describe('VentaDetalle', () => {
  const venta = {
    id: 5,
    numero: 20,
    total: 11.5,
    subtotal: 10,
    iva: 1.5,
    utilidad: 3,
    formaPago: 'Efectivo',
    lineas: [{ id: 1, producto: 'Arroz', cantidad: 1, precioSinIva: 10, total: 11.5 }],
  };

  async function abrir(permisos: string[]) {
    const http = preparar(permisos);
    const f = TestBed.createComponent(VentaDetalle);
    f.componentRef.setInput('id', '5');
    await f.whenStable();
    await pausa();
    http.expectOne((x) => x.url.endsWith('/api/v1/ventas/5')).flush(venta);
    await pausa();
    await f.whenStable();
    return { http, f, el: f.nativeElement as HTMLElement };
  }

  it('muestra la utilidad solo a quien ve costos y no ofrece anular sin permiso', async () => {
    const sin = await abrir(['REGISTRAR_VENTAS']);
    expect(sin.el.textContent).not.toContain('Utilidad');
    expect(sin.el.textContent).not.toContain('Anular venta');
    const con = await abrir(['REGISTRAR_VENTAS', 'VER_COSTOS_Y_UTILIDAD', 'ANULAR_VENTAS']);
    expect(con.el.textContent).toContain('Utilidad');
    expect(con.el.textContent).toContain('Anular venta');
  });

  it('anular exige motivo y manda la operación; la venta queda marcada como anulada', async () => {
    const { http, f, el } = await abrir(['ANULAR_VENTAS']);
    const boton = (t: string) =>
      [...el.querySelectorAll('button')].find((b) => b.textContent?.includes(t))!;
    boton('Anular venta').click();
    await f.whenStable();
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    http.expectNone((x) => x.method === 'POST');
    await f.whenStable();
    expect(el.textContent).toContain('Escribe el motivo');
    const m = el.querySelector<HTMLInputElement>('#motivo')!;
    m.value = 'Cliente se arrepintió';
    m.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/ventas/5/anular'));
    expect(r.request.body.motivo).toBe('Cliente se arrepintió');
    expect(r.request.body.operacionId).toBeTruthy();
    r.flush({ ...venta, anulada: true, motivoAnulacion: 'Cliente se arrepintió' });
    await pausa();
    await f.whenStable();
    expect(el.textContent).toContain('Motivo: Cliente se arrepintió');
    expect(el.textContent).not.toContain('Confirmar anulación');
  });
});
