import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { beforeEach, describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { LocalActivo } from '../../nucleo/local-activo';
import { Sesion } from '../../nucleo/sesion';
import { Carrito } from './carrito';
import { Venta } from './venta';

const pausa = () => new Promise((r) => setTimeout(r));

describe('Venta', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Venta>;
  let el: HTMLElement;

  beforeEach(async () => {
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
    f = TestBed.createComponent(Venta);
    el = f.nativeElement;
    await pausa();
    http
      .expectOne((r) => r.url.endsWith('/formas-pago'))
      .flush([
        { id: 1, nombre: 'Efectivo' },
        { id: 2, nombre: 'Transferencia' },
      ]);
    await pausa();
    await f.whenStable();
  });

  async function agregarArroz() {
    const input = el.querySelector<HTMLInputElement>('#busqueda')!;
    input.value = 'arroz';
    input.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    http
      .expectOne((r) => r.url.includes('/api/v1/productos') && r.params.get('q') === 'arroz')
      .flush({
        items: [{ id: 10, nombre: 'Arroz 1 kg', precioSinIva: 10, tarifaIvaPorcentaje: 15 }],
        total: 1,
      });
    await pausa();
    await f.whenStable();
  }

  const cobrar = () =>
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Cobrar'))!;

  it('un solo resultado entra directo a la venta y muestra el total con IVA', async () => {
    await agregarArroz();
    expect(el.textContent).toContain('Arroz 1 kg');
    expect(cobrar().textContent).toContain('$11,50');
  });

  it('registra la venta con operación única, la forma de pago y el local, y empieza otra', async () => {
    await agregarArroz();
    const operacion = TestBed.inject(Carrito).operacionId();
    cobrar().click();
    await pausa();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/api/v1/ventas'));
    expect(r.request.body).toMatchObject({
      operacionId: operacion,
      localId: 7,
      formaPagoId: 1,
      confirmaPrecioBajoCosto: false,
      lineas: [{ productoId: 10, cantidad: 1 }],
    });
    r.flush({ id: 1, numero: 42 });
    await pausa();
    await f.whenStable();
    expect(el.textContent).toContain('Venta 42 registrada por $11,50');
    expect(TestBed.inject(Carrito).vacio()).toBe(true);
    expect(TestBed.inject(Carrito).operacionId()).not.toBe(operacion);
  });

  it('si falla por stock marca la línea con lo que sí hay y conserva la operación para reintentar', async () => {
    await agregarArroz();
    const operacion = TestBed.inject(Carrito).operacionId();
    cobrar().click();
    await pausa();
    http
      .expectOne((x) => x.url.endsWith('/api/v1/ventas'))
      .flush(
        { code: 'STOCK_INSUFICIENTE', productoId: 10, disponible: 0.5 },
        { status: 409, statusText: 'Conflicto' },
      );
    await pausa();
    await f.whenStable();
    expect(el.textContent).toContain('Solo hay 0,5 en este local.');
    expect(TestBed.inject(Carrito).operacionId()).toBe(operacion);
    expect(TestBed.inject(Carrito).vacio()).toBe(false);
  });

  it('con precio bajo el costo pide confirmación y reenvía con la confirmación', async () => {
    await agregarArroz();
    cobrar().click();
    await pausa();
    http
      .expectOne((x) => x.url.endsWith('/api/v1/ventas'))
      .flush(
        { code: 'PRECIO_BAJO_COSTO', detail: 'Hay productos con un precio menor que su costo.' },
        { status: 409, statusText: 'Conflicto' },
      );
    await pausa();
    await f.whenStable();
    const seguir = [...el.querySelectorAll('button')].find((b) =>
      b.textContent?.includes('Vender de todos modos'),
    )!;
    seguir.click();
    await pausa();
    const r = http.expectOne((x) => x.url.endsWith('/api/v1/ventas'));
    expect(r.request.body.confirmaPrecioBajoCosto).toBe(true);
    r.flush({ id: 2, numero: 43 });
  });

  it('un código que no existe avisa sin romper la venta', async () => {
    const input = el.querySelector<HTMLInputElement>('#busqueda')!;
    input.value = '000111';
    input.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    http
      .expectOne((r) => r.url.includes('/api/v1/productos') && r.params.get('q') === '000111')
      .flush({ items: [], total: 0 });
    await pausa();
    http
      .expectOne((r) => r.url.includes('/api/v1/codigos/000111'))
      .flush({ code: 'NO_ENCONTRADO' }, { status: 404, statusText: 'No' });
    await pausa();
    await f.whenStable();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No encontramos «000111»');
  });

  it('sin permiso de clientes la venta es a consumidor final y no ofrece buscar', async () => {
    await agregarArroz();
    expect(el.querySelector('#buscar-cliente')).toBeNull();
  });

  it('con permiso permite elegir un cliente y lo envía en la venta', async () => {
    TestBed.inject(Sesion).yo.set({ cuentaId: 1, permisos: ['GESTIONAR_CLIENTES'] });
    await agregarArroz();
    expect(el.textContent).toContain('Consumidor final');
    const c = el.querySelector<HTMLInputElement>('#buscar-cliente')!;
    c.value = 'ana';
    c.dispatchEvent(new Event('input'));
    await new Promise((r) => setTimeout(r, 300));
    http
      .expectOne((r) => r.url.endsWith('/api/v1/clientes') && r.params.get('q') === 'ana')
      .flush({
        items: [{ id: 3, nombre: 'Ana Pérez', identificacion: '0102030405', activo: true }],
        total: 1,
      });
    await pausa();
    await f.whenStable();
    [...el.querySelectorAll('.resultados button')]
      .find((b) => b.textContent?.includes('Ana Pérez'))!
      .dispatchEvent(new Event('click'));
    await f.whenStable();
    expect(el.textContent).toContain('Cliente: Ana Pérez');
    cobrar().click();
    await pausa();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/api/v1/ventas'));
    expect(r.request.body.clienteId).toBe(3);
    r.flush({ id: 9, numero: 50 });
    await pausa();
    expect(TestBed.inject(Carrito).cliente()).toBeNull();
  });
});
