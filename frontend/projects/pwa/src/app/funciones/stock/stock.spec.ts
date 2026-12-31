import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { LocalActivo } from '../../nucleo/local-activo';
import { Stock } from './stock';

const pausa = () => new Promise((r) => setTimeout(r));

describe('Stock', () => {
  it('muestra las existencias del local y destaca lo que hay que reponer', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
        Api,
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const locales = TestBed.inject(LocalActivo);
    locales.locales.set([{ id: 7, nombre: 'Matriz' }]);
    locales.activo.set({ id: 7, nombre: 'Matriz' });
    locales.cargado.set(true);
    const f = TestBed.createComponent(Stock);
    await f.whenStable();
    await pausa();
    const r = http.expectOne(
      (x) => x.url.includes('/api/v1/stock') && x.params.get('localId') === '7',
    );
    r.flush({
      items: [
        {
          productoId: 1,
          nombre: 'Arroz',
          cantidad: 2.5,
          minimo: 5,
          unidad: 'kg',
          bajoMinimo: true,
        },
        {
          productoId: 2,
          nombre: 'Azúcar',
          cantidad: 40,
          minimo: 5,
          unidad: 'kg',
          bajoMinimo: false,
        },
      ],
      pagina: 0,
      total: 2,
    });
    await pausa();
    await f.whenStable();
    const filas = f.nativeElement.querySelectorAll('li');
    expect(filas.length).toBe(2);
    expect(filas[0].textContent).toContain('2,5 kg');
    expect(filas[0].textContent).toContain('Reponer (mínimo 5)');
    expect(filas[1].textContent).not.toContain('Reponer');
  });
});
