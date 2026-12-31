import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { Sesion } from './nucleo/sesion';

/** Raíz: avisos globales (FE-17) sobre el contenido. */
@Component({
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet],
  host: { '(window:online)': 'enLinea.set(true)', '(window:offline)': 'enLinea.set(false)' },
  template: `
    @if (!enLinea()) {
      <div class="aviso-global" role="status">
        Sin conexión. Puedes revisar la pantalla, pero no registrar cambios hasta volver a
        conectarte.
      </div>
    }
    @if (desactualizado()) {
      <div class="aviso-global" role="alert">
        Hay una versión nueva de la app.
        <button type="button" (click)="recargar()">Recargar</button>
      </div>
    }
    <router-outlet />
  `,
})
export class App {
  private readonly sesion = inject(Sesion);
  protected readonly enLinea = signal(typeof navigator === 'undefined' ? true : navigator.onLine);
  protected readonly desactualizado = computed(() => this.sesion.desactualizado());

  protected recargar(): void {
    location.reload();
  }
}
