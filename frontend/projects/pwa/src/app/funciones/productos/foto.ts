import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import { fotosQuitar, fotosSubir } from '@stockapp/api-client/inventario-negocio/functions';
import { mensajeDe } from '../../nucleo/errores';
import { prepararFoto } from './imagen';

/** Foto de un producto: ver, tomar o elegir una nueva y quitarla (FE-34). */
@Component({
  selector: 'app-foto-producto',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MatButton],
  template: `
    <section class="foto" aria-label="Foto del producto">
      @if (tiene()) {
        <img [src]="url()" [alt]="'Foto de ' + nombre()" width="160" height="160" loading="lazy" />
      } @else {
        <p class="vacio">Este producto no tiene foto.</p>
      }
      <label class="boton-archivo">
        <span>{{ tiene() ? 'Cambiar foto' : 'Agregar foto' }}</span>
        <input
          type="file"
          accept="image/jpeg,image/png,image/webp"
          capture="environment"
          (change)="elegir($any($event.target))"
          [disabled]="ocupado()"
        />
      </label>
      @if (tiene()) {
        <button mat-button type="button" [disabled]="ocupado()" (click)="quitar()">
          Quitar foto
        </button>
      }
      @if (error()) {
        <p class="error" role="alert">{{ error() }}</p>
      }
    </section>
  `,
})
export class FotoProducto {
  readonly productoId = input.required<number>();
  readonly nombre = input<string>('');
  readonly fotoClave = input<string | null | undefined>(null);
  /** Avisa al cambiar la foto (`true`) o al quitarla (`false`). */
  readonly cambio = output<boolean>();

  private readonly api = inject(Api);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  /** Distingue la foto nueva de la que el navegador guardó en su caché. */
  private readonly version = signal(0);
  private readonly hay = signal<boolean | null>(null);

  protected tiene(): boolean {
    return this.hay() ?? !!this.fotoClave();
  }

  protected url(): string {
    return `/api/v1/productos/${this.productoId()}/foto?v=${this.version()}`;
  }

  protected async elegir(entrada: HTMLInputElement): Promise<void> {
    const archivo = entrada.files?.[0];
    entrada.value = '';
    if (!archivo) {
      return;
    }
    this.error.set(null);
    this.ocupado.set(true);
    try {
      const listo = await prepararFoto(archivo);
      if ('error' in listo) {
        this.error.set(listo.error);
        return;
      }
      await this.api.invoke(fotosSubir, {
        id: this.productoId(),
        body: { archivo: listo.archivo },
      });
      this.version.update((v) => v + 1);
      this.hay.set(true);
      this.cambio.emit(true);
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async quitar(): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.api.invoke(fotosQuitar, { id: this.productoId() });
      this.hay.set(false);
      this.cambio.emit(false);
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.ocupado.set(false);
    }
  }
}
