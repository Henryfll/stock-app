import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { beforeEach, describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { LocalActivo } from '../../nucleo/local-activo';
import { Movimiento } from './movimiento';

const pausa = () => new Promise((r) => setTimeout(r));

describe('Movimiento', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Movimiento>;
  let el: HTMLElement;

  async function abrir(tipo: 'entrada' | 'baja') {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
        Api,
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const locales = TestBed.inject(LocalActivo);
    locales.activo.set({ id: 7, nombre: 'Matriz' });
    locales.cargado.set(true);
    f = TestBed.createComponent(Movimiento);
    f.componentRef.setInput('tipo', tipo);
    el = f.nativeElement;
    await f.whenStable();
    const q = el.querySelector<HTMLInputElement>('#busqueda')!;
    q.value = 'leche';
    q.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    http
      .expectOne((r) => r.url.includes('/api/v1/productos') && r.params.get('q') === 'leche')
      .flush({ items: [{ id: 5, nombre: 'Leche', controlaLotes: tipo === 'entrada' }], total: 1 });
    await pausa();
    await f.whenStable();
  }

  const poner = (id: string, valor: string) => {
    const i = el.querySelector<HTMLInputElement>(`#${id}`)!;
    i.value = valor;
    i.dispatchEvent(new Event('input'));
  };
  const registrar = async () => {
    [...el.querySelectorAll('button')]
      .find(
        (b) =>
          b.textContent?.includes('Registrar entrada') || b.textContent?.includes('Dar de baja'),
      )!
      .click();
    await pausa();
  };

  beforeEach(() => TestBed.resetTestingModule());

  it('una entrada con lotes exige lote y caducidad antes de enviar', async () => {
    await abrir('entrada');
    await registrar();
    await f.whenStable();
    http.expectNone((r) => r.method === 'POST');
    expect(el.textContent).toContain('controla lotes');
  });

  it('registra la entrada con costo decimal, lote y caducidad', async () => {
    await abrir('entrada');
    poner('c0', '12,5');
    poner('k0', '0,80');
    poner('l0', 'L-1');
    poner('f0', '2027-03-01');
    await registrar();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/api/v1/entradas'));
    expect(r.request.body).toMatchObject({
      localId: 7,
      lineas: [{ productoId: 5, cantidad: 12.5, costo: 0.8, lote: 'L-1', caducidad: '2027-03-01' }],
    });
    r.flush({ id: 1 });
    await pausa();
    await f.whenStable();
    expect(el.textContent).toContain('Entrada registrada.');
    expect(el.querySelector('ul.lineas')).toBeNull();
  });

  it('una baja exige motivo y marca la línea si no hay stock', async () => {
    await abrir('baja');
    await registrar();
    await f.whenStable();
    http.expectNone((r) => r.method === 'POST');
    expect(el.textContent).toContain('Escribe el motivo');
    poner('motivo', 'Vencido');
    poner('c0', '4');
    await registrar();
    http
      .expectOne((x) => x.url.endsWith('/api/v1/bajas'))
      .flush(
        { code: 'STOCK_INSUFICIENTE', productoId: 5, disponible: 1 },
        { status: 409, statusText: 'Conflicto' },
      );
    await pausa();
    await f.whenStable();
    expect(el.textContent).toContain('Solo hay 1 en este local.');
  });
});
