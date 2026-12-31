import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { FotoProducto } from './foto';
import { prepararFoto, validarFoto } from './imagen';

const pausa = () => new Promise((r) => setTimeout(r));
const archivo = (tipo: string, bytes: number) =>
  new File([new Uint8Array(bytes)], 'f', { type: tipo });

describe('imagen', () => {
  it('solo acepta JPEG, PNG y WebP', () => {
    expect(validarFoto({ type: 'image/png', size: 10 })).toBeNull();
    expect(validarFoto({ type: 'image/gif', size: 10 })).toContain('JPEG, PNG o WebP');
    expect(validarFoto({ type: 'application/pdf', size: 10 })).not.toBeNull();
  });

  it('una foto liviana se sube tal cual', async () => {
    const f = archivo('image/jpeg', 1000);
    const r = await prepararFoto(f);
    expect('archivo' in r && r.archivo).toBe(f);
  });

  it('una foto de más de 2 MB que no se puede reducir se rechaza con un motivo claro', async () => {
    const r = await prepararFoto(archivo('image/jpeg', 3 * 1024 * 1024));
    expect('error' in r && r.error).toContain('más de 2 MB');
  });
});

describe('FotoProducto', () => {
  function abrir(fotoClave: string | null) {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
        Api,
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(FotoProducto);
    f.componentRef.setInput('productoId', 9);
    f.componentRef.setInput('nombre', 'Arroz');
    f.componentRef.setInput('fotoClave', fotoClave);
    return { http, f, el: f.nativeElement as HTMLElement };
  }

  async function elegir(el: HTMLElement, a: File) {
    const input = el.querySelector<HTMLInputElement>('input[type="file"]')!;
    Object.defineProperty(input, 'files', { value: [a], configurable: true });
    input.dispatchEvent(new Event('change'));
    await pausa();
  }

  it('sube la foto como formulario y la muestra con una dirección nueva', async () => {
    const { http, f, el } = abrir(null);
    await f.whenStable();
    expect(el.querySelector('img')).toBeNull();
    await elegir(el, archivo('image/png', 500));
    const r = http.expectOne((x) => x.method === 'PUT' && x.url.endsWith('/productos/9/foto'));
    expect(r.request.body instanceof FormData).toBe(true);
    expect((r.request.body as FormData).get('archivo')).toBeTruthy();
    r.flush({ fotoClave: 'k' });
    await pausa();
    await f.whenStable();
    expect(el.querySelector('img')?.getAttribute('src')).toBe('/api/v1/productos/9/foto?v=1');
  });

  it('un archivo que no es imagen permitida no se envía', async () => {
    const { http, f, el } = abrir(null);
    await f.whenStable();
    await elegir(el, archivo('image/gif', 500));
    await f.whenStable();
    http.expectNone((x) => x.method === 'PUT');
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('JPEG, PNG o WebP');
  });

  it('quitar la foto la oculta', async () => {
    const { http, f, el } = abrir('k');
    await f.whenStable();
    expect(el.querySelector('img')).not.toBeNull();
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Quitar foto'))!.click();
    await pausa();
    http
      .expectOne((x) => x.method === 'DELETE' && x.url.endsWith('/productos/9/foto'))
      .flush(null, { status: 204, statusText: 'Sin contenido' });
    await pausa();
    await f.whenStable();
    expect(el.querySelector('img')).toBeNull();
  });
});
