import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Cantidad, Dinero } from '../../nucleo/dinero';
import { Carrito, totalesDeLinea } from './carrito';

const arroz = {
  productoId: 1,
  presentacionId: null,
  nombre: 'Arroz',
  presentacion: null,
  precioSinIva: Dinero.desdeApi(1.1),
  tarifaPorcentaje: 15,
};

describe('Carrito', () => {
  const nuevo = () => TestBed.inject(Carrito);

  it('acumula el mismo producto en una sola línea', () => {
    const c = nuevo();
    c.agregar(arroz);
    c.agregar(arroz);
    expect(c.lineas().length).toBe(1);
    expect(c.lineas()[0].cantidad.formatear()).toBe('2');
  });

  it('calcula igual que el servidor: redondeo por línea y IVA sobre la base', () => {
    const c = nuevo();
    c.agregar({ ...arroz, cantidad: Cantidad.desdeApi(3) });
    const t = totalesDeLinea(c.lineas()[0]);
    expect(t.bruto.toString()).toBe('3.30');
    expect(t.iva.toString()).toBe('0.50'); // 3.30 * 15 % = 0.495 -> 0.50
    expect(c.totales().total.toString()).toBe('3.80');
  });

  it('aplica descuento por porcentaje y por monto antes del IVA', () => {
    const c = nuevo();
    c.agregar({ ...arroz, precioSinIva: Dinero.desdeApi(10) });
    const clave = c.lineas()[0].clave;
    c.descuento(clave, 'PORCENTAJE', '10');
    expect(c.totales().total.toString()).toBe('10.35'); // 9.00 + 1.35
    c.descuento(clave, 'MONTO', '2,50');
    expect(c.totales().total.toString()).toBe('8.63'); // 7.50 + 1.125 -> 1.13
  });

  it('un descuento mayor que la línea es inválido y no se cobra', () => {
    const c = nuevo();
    c.agregar(arroz);
    c.descuento(c.lineas()[0].clave, 'MONTO', '50');
    expect(c.valido()).toBe(false);
    c.descuento(c.lineas()[0].clave, 'PORCENTAJE', '101');
    expect(c.valido()).toBe(false);
  });

  it('restar quita la línea al llegar a cero y vaciar renueva la operación', () => {
    const c = nuevo();
    c.agregar(arroz);
    const antes = c.operacionId();
    c.restar(c.lineas()[0].clave);
    expect(c.vacio()).toBe(true);
    c.vaciar();
    expect(c.operacionId()).not.toBe(antes);
  });

  it('marca el problema solo en la línea del producto afectado', () => {
    const c = nuevo();
    c.agregar(arroz);
    c.agregar({ ...arroz, productoId: 2, nombre: 'Azúcar' });
    c.marcarProblema(2, 'Solo hay 1');
    expect(c.lineas().map((l) => l.problema)).toEqual([undefined, 'Solo hay 1']);
  });
});
