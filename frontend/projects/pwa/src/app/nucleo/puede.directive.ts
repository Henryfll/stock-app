import { Directive, effect, inject, input, TemplateRef, ViewContainerRef } from '@angular/core';
import { Sesion } from './sesion';

/** `*puede="'GESTIONAR_PRODUCTOS'"`: muestra el bloque solo si el usuario tiene ese permiso (FE-11). Ocultar no reemplaza la validación del servidor. */
@Directive({ selector: '[puede]' })
export class PuedeDirective {
  private readonly sesion = inject(Sesion);
  private readonly plantilla = inject(TemplateRef<unknown>);
  private readonly contenedor = inject(ViewContainerRef);
  readonly puede = input.required<string>();
  private visible = false;

  constructor() {
    effect(() => {
      const permitido = this.sesion.puede(this.puede());
      if (permitido && !this.visible) {
        this.contenedor.createEmbeddedView(this.plantilla);
        this.visible = true;
      } else if (!permitido && this.visible) {
        this.contenedor.clear();
        this.visible = false;
      }
    });
  }
}
