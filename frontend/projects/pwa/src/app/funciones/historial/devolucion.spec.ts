import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { DevolucionCliente } from './devolucion';

const pausa = () => new Promise((r) => setTimeout(r));

describe('DevolucionCliente', () => {
  async function abrir() {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
        Api,
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(DevolucionCliente);
    f.componentRef.setInput('id', '5');
    await f.whenStable();
    await pausa();
    http
      .expectOne((x) => x.url.endsWith('/api/v1/ventas/5'))
      .flush({
        id: 5,
        numero: 20,
        total: 30,
        lineas: [
          { id: 11, producto: 'Arroz', cantidad: 3, devuelta: 1 },
          { id: 12, producto: 'Azúcar', cantidad: 2, devuelta: 2 },
        ],
      });
    await pausa();
    await f.whenStable();
    return { http, f, el: f.nativeElement as HTMLElement };
  }
  const poner = (el: HTMLElement, id: string, v: string) => {
    const i = el.querySelector<HTMLInputElement>(`#${id}`)!;
    i.value = v;
    i.dispatchEvent(new Event('input'));
  };
  const registrar = async (el: HTMLElement) => {
    [...el.querySelectorAll('button')]
      .find((b) => b.textContent?.includes('Registrar devolución'))!
      .click();
    await pausa();
  };

  it('solo ofrece lo que falta por devolver y rechaza pasarse del máximo', async () => {
    const { http, f, el } = await abrir();
    expect(el.textContent).toContain('Arroz');
    expect(el.textContent).not.toContain('Azúcar');
    expect(el.textContent).toContain('máximo 2');
    poner(el, 'motivo', 'Defectuoso');
    poner(el, 'd0', '3');
    await registrar(el);
    await f.whenStable();
    http.expectNone((x) => x.method === 'POST');
    expect(el.textContent).toContain('Solo se pueden devolver 2');
  });

  it('registra la devolución con motivo y si vuelve al stock, y regresa a la venta', async () => {
    const { http, el } = await abrir();
    poner(el, 'motivo', 'Defectuoso');
    poner(el, 'd0', '1,5');
    await registrar(el);
    const r = http.expectOne(
      (x) => x.method === 'POST' && x.url.endsWith('/api/v1/devoluciones/clientes'),
    );
    expect(r.request.body).toMatchObject({
      ventaId: 5,
      motivo: 'Defectuoso',
      regresaAlStock: true,
      lineas: [{ ventaLineaId: 11, cantidad: 1.5 }],
    });
    expect(r.request.body.operacionId).toBeTruthy();
    r.flush({ id: 1 });
    await pausa();
    expect(TestBed.inject(Router).url).toBe('/ventas/5');
  });

  it('exige el motivo y al menos una cantidad', async () => {
    const { http, f, el } = await abrir();
    await registrar(el);
    await f.whenStable();
    expect(el.textContent).toContain('Escribe el motivo');
    poner(el, 'motivo', 'x');
    await registrar(el);
    await f.whenStable();
    expect(el.textContent).toContain('al menos un producto');
    http.expectNone((x) => x.method === 'POST');
  });
});
