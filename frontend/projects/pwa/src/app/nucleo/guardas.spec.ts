import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, UrlTree } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { exigirPermiso, guardaDeApp, guardaDeInvitado, guardaDePrimerIngreso } from './guardas';
import { interceptorDeApi, interceptorDeErrores } from './interceptores';
import { Sesion } from './sesion';

describe('guardas', () => {
  let http: HttpTestingController;
  let sesion: Sesion;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        provideHttpClient(withInterceptors([interceptorDeApi, interceptorDeErrores])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    sesion = TestBed.inject(Sesion);
  });

  async function evaluar(guarda: typeof guardaDeApp, respuestaYo: object | null) {
    const resultado = TestBed.runInInjectionContext(() =>
      guarda({} as never, {} as never),
    ) as Promise<boolean | UrlTree>;
    await new Promise((r) => setTimeout(r));
    const r = http.expectOne('/api/v1/cuenta/yo');
    if (respuestaYo) {
      r.flush(respuestaYo);
    } else {
      r.flush({ code: 'NO_AUTENTICADO' }, { status: 401, statusText: 'No' });
    }
    return resultado;
  }

  const url = (r: boolean | UrlTree) =>
    r instanceof UrlTree ? TestBed.inject(Router).serializeUrl(r) : r;

  it('sin sesión, la app lleva al ingreso y no marca "sesión vencida"', async () => {
    expect(url(await evaluar(guardaDeApp, null))).toBe('/ingreso');
  });

  it('con sesión completa deja pasar', async () => {
    expect(
      url(await evaluar(guardaDeApp, { cuentaId: 1, estadoNegocio: 'ACTIVO', permisos: [] })),
    ).toBe(true);
  });

  it('con el primer ingreso pendiente solo deja ver ese flujo', async () => {
    expect(url(await evaluar(guardaDeApp, { cuentaId: 1, claveTemporal: true }))).toBe(
      '/primer-ingreso',
    );
  });

  it('con el negocio suspendido lleva a la pantalla de bloqueo', async () => {
    expect(url(await evaluar(guardaDeApp, { cuentaId: 1, estadoNegocio: 'SUSPENDIDO' }))).toBe(
      '/bloqueado',
    );
  });

  it('el ingreso no se muestra a quien ya tiene sesión', async () => {
    expect(url(await evaluar(guardaDeInvitado, { cuentaId: 1 }))).toBe('/');
  });

  it('el primer ingreso no se muestra cuando ya está completo', async () => {
    expect(url(await evaluar(guardaDePrimerIngreso, { cuentaId: 1, claveTemporal: false }))).toBe(
      '/',
    );
  });

  it('una ruta con permiso solo abre para quien lo tiene', () => {
    sesion.yo.set({ cuentaId: 1, permisos: ['VER_STOCK'] });
    expect(
      TestBed.runInInjectionContext(() => exigirPermiso('VER_STOCK')({} as never, {} as never)),
    ).toBe(true);
    expect(
      url(
        TestBed.runInInjectionContext(() =>
          exigirPermiso('ADMINISTRAR_EQUIPO')({} as never, {} as never),
        ) as UrlTree,
      ),
    ).toBe('/');
  });
});
