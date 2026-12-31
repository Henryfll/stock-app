import { describe, expect, it } from 'vitest';
import { Cantidad, Dinero } from './dinero';

describe('Dinero', () => {
  it('suma sin errores de coma flotante', () => {
    expect(Dinero.desdeApi(0.1).mas(Dinero.desdeApi(0.2)).toString()).toBe('0.30');
  });

  it('calcula el IVA y el total de una línea como el servidor (redondeo a centavos)', () => {
    const base = Dinero.desdeApi(10.01).por(Cantidad.desdeApi(3));
    expect(base.toString()).toBe('30.03');
    expect(base.porcentaje(15).toString()).toBe('4.50');
    expect(base.mas(base.porcentaje(15)).toString()).toBe('34.53');
  });

  it('multiplica por cantidades con decimales', () => {
    expect(Dinero.desdeApi(2.5).por(Cantidad.desdeApi(1.25)).toString()).toBe('3.13');
  });

  it('lee texto con coma o punto y rechaza lo inválido', () => {
    expect(Dinero.desdeTexto('12,5')?.toString()).toBe('12.50');
    expect(Dinero.desdeTexto('12.345')).toBeNull();
    expect(Dinero.desdeTexto('abc')).toBeNull();
    expect(Dinero.desdeTexto('-1')).toBeNull();
  });

  it('formatea en es-EC', () => {
    expect(Dinero.desdeApi(1234.5).formatear()).toBe('$1.234,50');
    expect(Dinero.desdeApi(0).formatear()).toBe('$0,00');
    expect(Dinero.desdeApi(1234567.89).formatear()).toBe('$1.234.567,89');
  });

  it('trata nulos del API como cero', () => {
    expect(Dinero.desdeApi(null).esCero()).toBe(true);
  });

  it('ida y vuelta con el API conserva el valor', () => {
    expect(Dinero.desdeApi(99999999999.99).aApi()).toBe(99999999999.99);
  });
});

describe('Cantidad', () => {
  it('acepta hasta tres decimales y exige mayor que cero', () => {
    expect(Cantidad.desdeTexto('1,5')?.formatear()).toBe('1,5');
    expect(Cantidad.desdeTexto('0,001')?.formatear()).toBe('0,001');
    expect(Cantidad.desdeTexto('0,0001')).toBeNull();
    expect(Cantidad.desdeTexto('0')).toBeNull();
  });

  it('no deja ceros sobrantes', () => {
    expect(Cantidad.desdeApi(2).formatear()).toBe('2');
    expect(Cantidad.desdeApi(1.25).formatear()).toBe('1,25');
  });

  it('suma y resta exacto', () => {
    expect(Cantidad.desdeApi(0.1).mas(Cantidad.desdeApi(0.2)).formatear()).toBe('0,3');
    expect(Cantidad.desdeApi(1).menos(Cantidad.desdeApi(0.4)).formatear()).toBe('0,6');
  });
});
