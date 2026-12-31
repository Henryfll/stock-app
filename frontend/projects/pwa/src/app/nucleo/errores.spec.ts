import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { describe, expect, it } from 'vitest';
import { aErrorApi, ErrorApi, mensajeDe } from './errores';

describe('errores del API', () => {
  it('lee el código y el detalle por campo del problem+json', () => {
    const e = aErrorApi(
      new HttpErrorResponse({
        status: 400,
        headers: new HttpHeaders({ 'X-Correlation-Id': 'abc' }),
        error: {
          code: 'VALIDACION',
          detail: 'Hay datos que corregir',
          errores: [{ campo: 'nombre', mensaje: 'obligatorio' }],
        },
      }),
    );
    expect(e.code).toBe('VALIDACION');
    expect(e.deCampo('nombre')).toBe('obligatorio');
    expect(e.deCampo('otro')).toBeNull();
    expect(e.correlacion).toBe('abc');
  });

  it('sin respuesta es SIN_CONEXION y un 401 sin cuerpo es NO_AUTENTICADO', () => {
    expect(aErrorApi(new HttpErrorResponse({ status: 0 })).code).toBe('SIN_CONEXION');
    expect(aErrorApi(new HttpErrorResponse({ status: 401 })).code).toBe('NO_AUTENTICADO');
  });

  it('un código desconocido muestra un mensaje genérico con el identificador de soporte', () => {
    const texto = mensajeDe(new ErrorApi('RARO', 500, '', [], 'xyz-1'));
    expect(texto).toContain('xyz-1');
  });

  it('decide el mensaje por código y no por el texto del servidor', () => {
    expect(mensajeDe(new ErrorApi('STOCK_INSUFICIENTE', 409, 'texto cualquiera'))).toBe(
      'No hay stock suficiente.',
    );
  });
});
