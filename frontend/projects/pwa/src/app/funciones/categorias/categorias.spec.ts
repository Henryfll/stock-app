import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { Categorias } from './categorias';

const pausa = () => new Promise((r) => setTimeout(r));

describe('Categorias', () => {
  async function abrir() {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
        Api,
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(Categorias);
    await f.whenStable();
    await pausa();
    http
      .expectOne(
        (x) => x.url.endsWith('/api/v1/categorias') && x.params.get('soloActivas') === 'false',
      )
      .flush([
        { id: 1, nombre: 'Granos', activa: true },
        { id: 2, nombre: 'Viejo', activa: false },
      ]);
    await pausa();
    await f.whenStable();
    return { http, f, el: f.nativeElement as HTMLElement };
  }
  const boton = (el: HTMLElement, t: string) =>
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes(t))!;

  it('muestra también las desactivadas y permite reactivarlas', async () => {
    const { http, f, el } = await abrir();
    expect(el.querySelectorAll('.etiqueta').length).toBe(1);
    boton(el, 'Reactivar').click();
    await pausa();
    http
      .expectOne((x) => x.method === 'POST' && x.url.endsWith('/categorias/2/activar'))
      .flush({ id: 2, activa: true });
    await pausa();
    http
      .expectOne((x) => x.method === 'GET')
      .flush([
        { id: 1, nombre: 'Granos', activa: true },
        { id: 2, nombre: 'Viejo', activa: true },
      ]);
    await pausa();
    await f.whenStable();
    expect(el.querySelectorAll('.etiqueta').length).toBe(0);
  });

  it('crea una categoría y explica el conflicto de nombre repetido', async () => {
    const { http, f, el } = await abrir();
    const i = el.querySelector<HTMLInputElement>('#nueva')!;
    i.value = 'Lácteos';
    i.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/api/v1/categorias'));
    expect(r.request.body).toEqual({ nombre: 'Lácteos' });
    r.flush(
      { code: 'CONFLICTO', detail: 'Ya tienes una categoría con ese nombre.' },
      { status: 409, statusText: 'Conflicto' },
    );
    await pausa();
    await f.whenStable();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain(
      'Ya tienes una categoría con ese nombre',
    );
  });

  it('renombrar usa el nombre nuevo y exige que no esté vacío', async () => {
    const { http, f, el } = await abrir();
    boton(el, 'Renombrar').click();
    await f.whenStable();
    const i = el.querySelector<HTMLInputElement>('#n1')!;
    i.value = '';
    i.dispatchEvent(new Event('input'));
    el.querySelector('li form')!.dispatchEvent(new Event('submit'));
    await pausa();
    await f.whenStable();
    http.expectNone((x) => x.method === 'PUT');
    expect(el.textContent).toContain('Escribe el nombre de la categoría');
    i.value = 'Cereales';
    i.dispatchEvent(new Event('input'));
    el.querySelector('li form')!.dispatchEvent(new Event('submit'));
    await pausa();
    expect(
      http.expectOne((x) => x.method === 'PUT' && x.url.endsWith('/categorias/1')).request.body,
    ).toEqual({ nombre: 'Cereales' });
  });
});
