import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { PuedeDirective } from './puede.directive';
import { Sesion } from './sesion';

@Component({
  imports: [PuedeDirective],
  template: `<button *puede="'ANULAR_VENTAS'">Anular</button>`,
})
class Prueba {}

describe('*puede', () => {
  it('muestra la opción solo con el permiso y reacciona si cambia', async () => {
    const fixture = TestBed.createComponent(Prueba);
    const sesion = TestBed.inject(Sesion);
    sesion.yo.set({ cuentaId: 1, permisos: [] });
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('button')).toBeNull();

    sesion.yo.set({ cuentaId: 1, permisos: ['ANULAR_VENTAS'] });
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('button')?.textContent).toContain('Anular');

    sesion.olvidar();
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('button')).toBeNull();
  });
});
