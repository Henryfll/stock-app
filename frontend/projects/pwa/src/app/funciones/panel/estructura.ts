import { PuedeDirective } from '../../nucleo/puede.directive';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { Sesion } from '../../nucleo/sesion';

/**
 * FE-16: estructura de la app con navegación inferior en el celular y lateral en la computadora (el CSS cambia la posición, el contenido es el mismo).
 * Las opciones se suman aquí con `*puede="'PERMISO'"` a medida que existe cada pantalla (FE-11); el servidor vuelve a validar.
 */
@Component({
  selector: 'app-estructura',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, MatButton, PuedeDirective],
  template: `
    <header class="barra">
      <strong>Stock App</strong>
      <span class="usuario">{{ sesion.yo()?.nombre }}</span>
      <button mat-button type="button" (click)="salir()">Salir</button>
    </header>
    <nav class="navegacion" aria-label="Principal">
      <a routerLink="/panel" routerLinkActive="activa">Panel</a>
      <a *puede="'VER_STOCK'" routerLink="/productos" routerLinkActive="activa">Productos</a>
      <a *puede="'VER_STOCK'" routerLink="/stock" routerLinkActive="activa">Stock</a>
      <a *puede="'REGISTRAR_VENTAS'" routerLink="/vender" routerLinkActive="activa">Vender</a>
      <a *puede="'REGISTRAR_VENTAS'" routerLink="/ventas" routerLinkActive="activa">Ventas</a>
      <a *puede="'GESTIONAR_CLIENTES'" routerLink="/clientes" routerLinkActive="activa">Clientes</a>
    </nav>
    <div class="contenido"><router-outlet /></div>
  `,
})
export class Estructura {
  protected readonly sesion = inject(Sesion);
  private readonly router = inject(Router);

  protected async salir(): Promise<void> {
    await this.sesion.salir();
    await this.router.navigateByUrl('/ingreso');
  }
}
