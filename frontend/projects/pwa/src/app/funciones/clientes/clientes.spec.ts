import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { Sesion } from '../../nucleo/sesion';
import { ClienteFormulario } from './formulario';
import { Clientes } from './lista';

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
  return TestBed.inject(HttpTestingController);
}

describe('Clientes', () => {
  it('lista solo los activos por defecto y marca los desactivados cuando se piden', async () => {
    const http = preparar(['GESTIONAR_CLIENTES']);
    const f = TestBed.createComponent(Clientes);
    await f.whenStable();
    await pausa();
    const r = http.expectOne((x) => x.url.endsWith('/api/v1/clientes'));
    expect(r.request.params.get('soloActivos')).toBe('true');
    r.flush({
      items: [
        { id: 1, nombre: 'Ana', identificacion: '0102030405', activo: true },
        { id: 2, nombre: 'Luis', activo: false },
      ],
      total: 2,
    });
    await pausa();
    await f.whenStable();
    const el: HTMLElement = f.nativeElement;
    expect(el.textContent).toContain('Ana');
    expect(el.querySelectorAll('.etiqueta').length).toBe(1);
    expect(el.textContent).toContain('Nuevo cliente');
  });
});

describe('ClienteFormulario', () => {
  const abrir = async (permisos: string[], id?: string) => {
    const http = preparar(permisos);
    const f = TestBed.createComponent(ClienteFormulario);
    if (id) {
      f.componentRef.setInput('id', id);
    }
    await f.whenStable();
    await pausa();
    return { http, f, el: f.nativeElement as HTMLElement };
  };
  const poner = (el: HTMLElement, id: string, v: string) => {
    const i = el.querySelector<HTMLInputElement | HTMLSelectElement>(`#${id}`)!;
    i.value = v;
    i.dispatchEvent(new Event(i instanceof HTMLSelectElement ? 'change' : 'input'));
  };

  it('pide la identificación solo si se elige un tipo y crea el cliente', async () => {
    const { http, f, el } = await abrir(['GESTIONAR_CLIENTES']);
    expect(el.querySelector('#identificacion')).toBeNull();
    poner(el, 'nombre', ' Ana Pérez ');
    poner(el, 'tipo', 'CEDULA');
    await f.whenStable();
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    http.expectNone((x) => x.method === 'POST');
    await f.whenStable();
    expect(el.textContent).toContain('Escribe la identificación');
    poner(el, 'identificacion', '0102030405');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/api/v1/clientes'));
    expect(r.request.body).toMatchObject({
      nombre: 'Ana Pérez',
      tipoIdentificacion: 'CEDULA',
      identificacion: '0102030405',
    });
    r.flush({ id: 3 });
    await pausa();
    expect(TestBed.inject(Router).url).toBe('/clientes');
  });

  it('un RUC inválido se explica y desactivar solo se ofrece con permiso', async () => {
    const { http, f, el } = await abrir(['GESTIONAR_CLIENTES', 'DESACTIVAR_CLIENTES'], '4');
    http
      .expectOne((x) => x.url.endsWith('/clientes/4'))
      .flush({
        id: 4,
        nombre: 'Casa',
        tipoIdentificacion: 'RUC',
        identificacion: '123',
        activo: true,
        ventas: [],
      });
    await pausa();
    await f.whenStable();
    expect(el.textContent).toContain('Desactivar cliente');
    expect(el.textContent).toContain('Todavía no tiene compras');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
    http
      .expectOne((x) => x.method === 'PUT')
      .flush({ code: 'RUC_INVALIDO' }, { status: 422, statusText: 'No' });
    await pausa();
    await f.whenStable();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('El RUC no es válido');
  });
});
