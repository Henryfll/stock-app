import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { Sesion } from '../../nucleo/sesion';

/** Pantalla inicial. El panel con ventas, utilidad y stock bajo (FE-60) se construye sobre el contrato de ventas. */
@Component({
  selector: 'app-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Hola, {{ sesion.yo()?.nombre }}</h1>
    <p>Aquí verás el resumen de tu negocio.</p>
  `,
})
export class Panel {
  protected readonly sesion = inject(Sesion);
}
