import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { LocalActivo } from '../../nucleo/local-activo';
import { Sesion } from '../../nucleo/sesion';
import { ConteoDetalle } from './detalle';
import { Conteos } from './lista';

const pausa = () => new Promise((r) => setTimeout(r));

function preparar(permisos: string[]) {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', children: [] }]),
      provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
      provideHttpClientTesting(),
      Api,
    ],
  });
  TestBed.inject(Sesion).yo.set({ cuentaId: 1, permisos });
  const locales = TestBed.inject(LocalActivo);
  locales.locales.set([{ id: 7, nombre: 'Matriz' }]);
  locales.activo.set({ id: 7, nombre: 'Matriz' });
  locales.cargado.set(true);
  return TestBed.inject(HttpTestingController);
}

describe('Conteos', () => {
  it('lista los conteos y empieza uno nuevo en el local activo', async () => {
    const http = preparar(['HACER_CONTEOS']);
    const f = TestBed.createComponent(Conteos);
    await f.whenStable();
    await pausa();
    http
      .expectOne((x) => x.url.endsWith('/api/v1/conteos') && x.method === 'GET')
      .flush([
        { id: 4, localId: 7, estado: 'ENVIADO', horaCorte: '2026-01-05T15:00:00Z', lineas: [] },
      ]);
    await pausa();
    await f.whenStable();
    const el: HTMLElement = f.nativeElement;
    expect(el.textContent).toContain('Conteo 4 · Matriz');
    expect(el.textContent).toContain('Esperando aprobación');
    [...el.querySelectorAll('button')]
      .find((b) => b.textContent?.includes('Empezar un conteo'))!
      .click();
    await pausa();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/api/v1/conteos'));
    expect(r.request.body).toEqual({ localId: 7 });
    r.flush({ id: 9, localId: 7, estado: 'ABIERTO' });
    await pausa();
    expect(TestBed.inject(Router).url).toBe('/conteos/9');
  });
});

describe('ConteoDetalle', () => {
  const linea = { productoId: 5, producto: 'Leche', esperado: 10, contado: 8, diferencia: -2 };

  async function abrir(permisos: string[], estado: string) {
    const http = preparar(permisos);
    const f = TestBed.createComponent(ConteoDetalle);
    f.componentRef.setInput('id', '9');
    await f.whenStable();
    await pausa();
    http
      .expectOne((x) => x.url.endsWith('/api/v1/conteos/9'))
      .flush({ id: 9, localId: 7, estado, lineas: [linea] });
    await pausa();
    await f.whenStable();
    return { http, f, el: f.nativeElement as HTMLElement };
  }
  const boton = (el: HTMLElement, t: string) =>
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes(t));

  it('contar un producto suma una unidad y muestra la diferencia con lo esperado', async () => {
    const { http, f, el } = await abrir(['HACER_CONTEOS'], 'ABIERTO');
    expect(el.textContent).toContain('Esperado 10');
    expect(el.textContent).toContain('Diferencia -2');
    const q = el.querySelector<HTMLInputElement>('#busqueda')!;
    q.value = 'leche';
    q.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    http
      .expectOne((x) => x.url.includes('/api/v1/productos') && x.params.get('q') === 'leche')
      .flush({ items: [{ id: 5, nombre: 'Leche' }], total: 1 });
    await pausa();
    const r = http.expectOne((x) => x.method === 'PUT' && x.url.endsWith('/conteos/9/lineas'));
    expect(r.request.body).toEqual({ productoId: 5, cantidad: 1, sumar: true });
    r.flush({ id: 9, estado: 'ABIERTO', lineas: [{ ...linea, contado: 9, diferencia: -1 }] });
    await pausa();
    await f.whenStable();
    expect(el.textContent).toContain('Diferencia -1');
  });

  it('corregir una cantidad la reemplaza y acepta cero', async () => {
    const { http, el } = await abrir(['HACER_CONTEOS'], 'ABIERTO');
    const i = el.querySelector<HTMLInputElement>('#q0')!;
    i.value = '0';
    i.dispatchEvent(new Event('change'));
    await pausa();
    const r = http.expectOne((x) => x.method === 'PUT');
    expect(r.request.body).toMatchObject({ productoId: 5, cantidad: 0, sumar: false });
    r.flush({ id: 9, estado: 'ABIERTO', lineas: [] });
  });

  it('aprobar solo se ofrece con permiso, avisa que cambia el stock y manda la operación', async () => {
    const sin = await abrir(['HACER_CONTEOS'], 'ENVIADO');
    expect(boton(sin.el, 'Aprobar')).toBeUndefined();
    const { http, f, el } = await abrir(['HACER_CONTEOS', 'APROBAR_AJUSTES_DE_CONTEO'], 'ENVIADO');
    expect(el.textContent).toContain('No se puede deshacer');
    boton(el, 'Aprobar')!.click();
    await pausa();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/conteos/9/aprobar'));
    expect(r.request.body.operacionId).toBeTruthy();
    r.flush({ id: 9, estado: 'APROBADO', lineas: [linea] });
    await pausa();
    await f.whenStable();
    expect(el.textContent).toContain('Aprobado');
    expect(boton(el, 'Aprobar')).toBeUndefined();
  });
});
