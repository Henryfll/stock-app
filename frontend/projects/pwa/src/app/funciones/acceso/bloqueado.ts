import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { Router } from '@angular/router';
import { Sesion } from '../../nucleo/sesion';

/** FE-08: negocio suspendido o dado de baja; reemplaza toda la navegación. */
@Component({
  selector: 'app-bloqueado',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MatButton],
  template: `
    <main class="tarjeta-acceso">
      <h1>Tu negocio no está disponible</h1>
      <p>
        {{ baja ? 'Tu negocio fue dado de baja.' : 'Tu negocio está suspendido.' }} Para volver a
        usar la app, comunícate con el soporte de la plataforma.
      </p>
      <button mat-stroked-button type="button" (click)="salir()">Cerrar sesión</button>
    </main>
  `,
})
export class Bloqueado {
  private readonly sesion = inject(Sesion);
  private readonly router = inject(Router);
  protected readonly baja = this.sesion.yo()?.estadoNegocio === 'DADO_DE_BAJA';

  protected async salir(): Promise<void> {
    await this.sesion.salir();
    await this.router.navigateByUrl('/ingreso');
  }
}
