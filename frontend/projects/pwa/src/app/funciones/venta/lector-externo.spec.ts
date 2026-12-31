import { describe, expect, it } from 'vitest';
import { LectorExterno } from './lector-externo';

function teclear(lector: LectorExterno, texto: string, inicio: number, paso: number): number {
  let t = inicio;
  for (const c of texto) {
    lector.tecla(c, t);
    t += paso;
  }
  return t;
}

describe('LectorExterno', () => {
  it('entrega el código cuando los caracteres llegan rápido y termina con Enter', () => {
    const leidos: string[] = [];
    const lector = new LectorExterno((c) => leidos.push(c));
    const t = teclear(lector, '7861234567890', 1000, 10);
    lector.tecla('Enter', t);
    expect(leidos).toEqual(['7861234567890']);
  });

  it('no confunde a una persona escribiendo (más lenta) con un lector', () => {
    const leidos: string[] = [];
    const lector = new LectorExterno((c) => leidos.push(c));
    const t = teclear(lector, '12345', 1000, 200);
    lector.tecla('Enter', t);
    expect(leidos).toEqual([]);
  });

  it('descarta restos de una lectura incompleta cuando pasa una pausa', () => {
    const leidos: string[] = [];
    const lector = new LectorExterno((c) => leidos.push(c));
    teclear(lector, '99', 1000, 10);
    const t = teclear(lector, '55555', 5000, 10);
    lector.tecla('Enter', t);
    expect(leidos).toEqual(['55555']);
  });

  it('dos lecturas seguidas se entregan por separado', () => {
    const leidos: string[] = [];
    const lector = new LectorExterno((c) => leidos.push(c));
    let t = teclear(lector, 'AAAA1', 1000, 10);
    lector.tecla('Enter', t);
    t = teclear(lector, 'BBBB2', t + 20, 10);
    lector.tecla('Enter', t);
    expect(leidos).toEqual(['AAAA1', 'BBBB2']);
  });
});
