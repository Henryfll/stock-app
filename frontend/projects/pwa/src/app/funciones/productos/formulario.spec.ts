import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { beforeEach, describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { Sesion } from '../../nucleo/sesion';
import { ProductoFormulario } from './formulario';

const pausa = () => new Promise((r) => setTimeout(r));

describe('ProductoFormulario', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<ProductoFormulario>;
  let el: HTMLElement;

  async function abrir(id?: string) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
        Api,
      ],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(Sesion).yo.set({
      cuentaId: 1,
      permisos: ['GESTIONAR_PRODUCTOS', 'VER_COSTOS_Y_UTILIDAD', 'ADMINISTRAR_CATEGORIAS'],
    });
    f = TestBed.createComponent(ProductoFormulario);
    if (id) {
      f.componentRef.setInput('id', id);
    }
    el = f.nativeElement;
    await pausa();
    http.expectOne((r) => r.url.includes('/categorias')).flush([{ id: 1, nombre: 'Granos' }]);
    http
      .expectOne((r) => r.url.includes('/unidades'))
      .flush([{ id: 2, nombre: 'Kilo', abreviatura: 'kg' }]);
    http
      .expectOne((r) => r.url.includes('/tarifas-iva'))
      .flush([{ id: 3, nombre: 'IVA 15 %', porcentaje: 15 }]);
    await pausa();
    if (id) {
      http
        .expectOne((r) => r.url.endsWith(`/productos/${id}`))
        .flush({
          id: 9,
          nombre: 'Arroz',
          codigoPrincipal: '123',
          categoriaId: 1,
          unidadId: 2,
          tarifaIvaId: 3,
          precioSinIva: 10,
          costo: 7.5,
          stockMinimo: 2,
          controlaLotes: false,
          version: 4,
        });
      await pausa();
    }
    await f.whenStable();
  }

  const escribir = (id: string, valor: string) => {
    const i = el.querySelector<HTMLInputElement>(`#${id}`)!;
    i.value = valor;
    i.dispatchEvent(new Event('input'));
  };
  const elegir = (id: string, valor: string) => {
    const s = el.querySelector<HTMLSelectElement>(`#${id}`)!;
    s.selectedIndex = [...s.options].findIndex((o) => o.textContent?.includes(valor));
    s.dispatchEvent(new Event('change'));
  };
  const enviar = async () => {
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await pausa();
  };

  beforeEach(() => TestBed.resetTestingModule());

  it('no envía si faltan datos y marca los campos', async () => {
    await abrir();
    await enviar();
    await f.whenStable();
    http.expectNone((r) => r.method === 'POST');
    expect(el.textContent).toContain('Escribe el nombre del producto');
  });

  it('crea el producto con precio decimal exacto y muestra el precio con IVA', async () => {
    await abrir();
    escribir('nombre', ' Arroz 1 kg ');
    escribir('codigo', '786');
    elegir('categoria', 'Granos');
    elegir('unidad', 'Kilo');
    elegir('tarifa', 'IVA 15');
    escribir('precio', '1,10');
    escribir('costo', '0.80');
    await f.whenStable();
    expect(el.textContent).toContain('$1,27'); // 1.10 + 0.165 -> 1.27
    await enviar();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/api/v1/productos'));
    expect(r.request.body).toMatchObject({
      nombre: 'Arroz 1 kg',
      codigo: '786',
      categoriaId: 1,
      unidadId: 2,
      tarifaIvaId: 3,
      precioSinIva: 1.1,
      costo: 0.8,
      controlaLotes: false,
    });
    r.flush({ id: 1 });
    await pausa();
    expect(TestBed.inject(Router).url).toBe('/productos');
  });

  it('al editar carga los datos y envía la versión; un conflicto se explica', async () => {
    await abrir('9');
    expect((el.querySelector('#nombre') as HTMLInputElement).value).toBe('Arroz');
    escribir('precio', '11');
    await enviar();
    const r = http.expectOne((x) => x.method === 'PUT' && x.url.endsWith('/productos/9'));
    expect(r.request.body).toMatchObject({ version: 4, precioSinIva: 11, costo: 7.5 });
    r.flush({ code: 'CONFLICTO' }, { status: 409, statusText: 'Conflicto' });
    await pausa();
    await f.whenStable();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Otra persona modificó');
  });

  it('un código repetido se informa con claridad', async () => {
    await abrir('9');
    await enviar();
    http
      .expectOne((x) => x.method === 'PUT')
      .flush({ code: 'CODIGO_DUPLICADO' }, { status: 409, statusText: 'Conflicto' });
    await pausa();
    await f.whenStable();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain(
      'Ese código ya lo usa otro producto',
    );
  });

  it('permite crear una categoría sin salir del formulario y la deja elegida', async () => {
    await abrir();
    const nueva = el.querySelector<HTMLInputElement>('#categoria-nueva')!;
    nueva.value = 'Lácteos';
    [...el.querySelectorAll('button')]
      .find((b) => b.textContent?.includes('Crear y elegir'))!
      .click();
    await pausa();
    const r = http.expectOne((x) => x.method === 'POST' && x.url.endsWith('/api/v1/categorias'));
    expect(r.request.body).toEqual({ nombre: 'Lácteos' });
    r.flush({ id: 44, nombre: 'Lácteos', activa: true });
    await pausa();
    await f.whenStable();
    const select = el.querySelector<HTMLSelectElement>('#categoria')!;
    expect(select.options[select.selectedIndex].textContent).toContain('Lácteos');
  });

  it('la foto solo se ofrece cuando el producto ya existe', async () => {
    await abrir();
    expect(el.querySelector('app-foto-producto')).toBeNull();
    expect(el.textContent).toContain('Guarda el producto para poder agregarle una foto');
  });

  it('al editar un producto se muestra la foto', async () => {
    await abrir('9');
    expect(el.querySelector('app-foto-producto')).not.toBeNull();
  });
});
