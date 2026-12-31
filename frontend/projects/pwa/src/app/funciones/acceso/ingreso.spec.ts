import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from '../../nucleo/interceptores';
import { Ingreso } from './ingreso';

describe('Ingreso', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  function escribir(el: HTMLElement, nombre: string, valor: string) {
    const input = el.querySelector<HTMLInputElement>(`input[formcontrolname="${nombre}"]`)!;
    input.value = valor;
    input.dispatchEvent(new Event('input'));
  }

  it('no envía nada si faltan datos y marca los campos', async () => {
    const f = TestBed.createComponent(Ingreso);
    await f.whenStable();
    f.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
    await f.whenStable();
    http.expectNone('/api/v1/auth/login');
    expect(f.nativeElement.textContent).toContain('Escribe tu correo');
  });

  it('muestra el mensaje del código de error del servidor, sin revelar si el correo existe', async () => {
    const f = TestBed.createComponent(Ingreso);
    await f.whenStable();
    escribir(f.nativeElement, 'correo', 'ana@tienda.ec');
    escribir(f.nativeElement, 'clave', 'incorrecta');
    f.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
    await new Promise((r) => setTimeout(r));
    http
      .expectOne('/api/v1/auth/login')
      .flush({ code: 'CREDENCIALES_INVALIDAS', detail: 'x' }, { status: 401, statusText: 'No' });
    await new Promise((r) => setTimeout(r));
    await f.whenStable();
    expect(f.nativeElement.querySelector('[role="alert"]')?.textContent).toContain(
      'Correo o contraseña incorrectos',
    );
    expect(f.nativeElement.querySelector('button[type="submit"]').disabled).toBe(false);
  });

  it('al ingresar con éxito lee la sesión y entra a la app', async () => {
    const f = TestBed.createComponent(Ingreso);
    const router = TestBed.inject(Router);
    await f.whenStable();
    escribir(f.nativeElement, 'correo', 'ana@tienda.ec');
    escribir(f.nativeElement, 'clave', 'secreta123');
    f.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
    await new Promise((r) => setTimeout(r));
    http.expectOne('/api/v1/auth/login').flush({ claveTemporal: false, terminosPendientes: false });
    await new Promise((r) => setTimeout(r));
    http.expectOne('/api/v1/cuenta/yo').flush({ cuentaId: 1, nombre: 'Ana', permisos: [] });
    await new Promise((r) => setTimeout(r));
    await f.whenStable();
    expect(router.url).toBe('/');
  });
});
