import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { interceptorDeApi, interceptorDeErrores } from './interceptores';
import { Sesion } from './sesion';

describe('Sesion', () => {
  let sesion: Sesion;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
      ],
    });
    sesion = TestBed.inject(Sesion);
    http = TestBed.inject(HttpTestingController);
  });

  it('carga el contexto del usuario y sus permisos, con los encabezados del gateway', async () => {
    const carga = sesion.cargar();
    const r = http.expectOne('/api/v1/cuenta/yo');
    expect(r.request.withCredentials).toBe(true);
    expect(r.request.headers.get('X-App-Requested-By')).toBe('stockapp');
    expect(r.request.headers.get('X-App-Version')).toBeTruthy();
    expect(r.request.headers.get('X-Correlation-Id')).toBeTruthy();
    r.flush({
      cuentaId: 1,
      tipo: 'NEGOCIO',
      nombre: 'Ana',
      esDueno: false,
      permisos: ['REGISTRAR_VENTAS'],
      locales: [3],
      estadoNegocio: 'ACTIVO',
    });
    await carga;
    expect(sesion.autenticada()).toBe(true);
    expect(sesion.puede('REGISTRAR_VENTAS')).toBe(true);
    expect(sesion.puede('GESTIONAR_EQUIPO')).toBe(false);
    expect(sesion.primerIngresoPendiente()).toBe(false);
  });

  it('un 401 deja al usuario sin sesión pero con la lectura resuelta', async () => {
    const carga = sesion.cargar();
    http
      .expectOne('/api/v1/cuenta/yo')
      .flush({ code: 'NO_AUTENTICADO' }, { status: 401, statusText: 'No' });
    await carga;
    expect(sesion.autenticada()).toBe(false);
    expect(sesion.resuelta()).toBe(true);
  });

  it('detecta primer ingreso pendiente y negocio suspendido', async () => {
    const carga = sesion.cargar();
    http.expectOne('/api/v1/cuenta/yo').flush({
      cuentaId: 1,
      claveTemporal: true,
      terminosPendientes: false,
      estadoNegocio: 'SUSPENDIDO',
      permisos: [],
    });
    await carga;
    expect(sesion.primerIngresoPendiente()).toBe(true);
    expect(sesion.bloqueado()).toBe(true);
  });

  it('al ingresar envía las credenciales y vuelve a leer el contexto', async () => {
    const ingreso = sesion.ingresar('a@b.ec', 'secreta');
    const login = http.expectOne('/api/v1/auth/login');
    expect(login.request.body).toEqual({ correo: 'a@b.ec', clave: 'secreta' });
    login.flush({ claveTemporal: false, terminosPendientes: false });
    await new Promise((r) => setTimeout(r));
    http.expectOne('/api/v1/cuenta/yo').flush({ cuentaId: 1, nombre: 'Ana', permisos: [] });
    await ingreso;
    expect(sesion.yo()?.nombre).toBe('Ana');
  });

  it('salir vacía el estado aunque el servidor falle', async () => {
    sesion.yo.set({ cuentaId: 1 });
    const salida = sesion.salir().catch(() => undefined);
    await new Promise((r) => setTimeout(r));
    http.expectOne('/api/v1/auth/logout').flush(null, { status: 500, statusText: 'x' });
    await salida;
    expect(sesion.autenticada()).toBe(false);
  });
});
