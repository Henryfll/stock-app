import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatCheckbox } from '@angular/material/checkbox';
import { MatError, MatFormField, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { Router } from '@angular/router';
import { Api as ApiIdentidad } from '@stockapp/api-client/identidad-negocio/api';
import {
  cuentaAceptarTerminos,
  cuentaCambiarClave,
} from '@stockapp/api-client/identidad-negocio/functions';
import { Api as ApiPlataforma } from '@stockapp/api-client/plataforma-negocio/api';
import { duenoAceptar, duenoAviso } from '@stockapp/api-client/plataforma-negocio/functions';
import { Aviso } from '@stockapp/api-client/plataforma-negocio/models/aviso';
import { mensajeDe } from '../../nucleo/errores';
import { Sesion } from '../../nucleo/sesion';

export function coinciden(a: string, b: string) {
  return (grupo: AbstractControl): ValidationErrors | null =>
    grupo.get(a)?.value === grupo.get(b)?.value ? null : { noCoinciden: true };
}

/** Medidor sencillo de contraseña (FE-04): el servidor decide si es una de las comunes; aquí solo se orienta. */
export function fuerza(clave: string): 0 | 1 | 2 | 3 {
  if (clave.length < 8) {
    return 0;
  }
  const clases = [/[a-z]/, /[A-Z]/, /\d/, /[^A-Za-z0-9]/].filter((r) => r.test(clave)).length;
  return clave.length >= 12 && clases >= 3 ? 3 : clases >= 3 ? 2 : 1;
}

/** FE-02: cambiar la contraseña temporal y aceptar los términos (y, el dueño, el aviso de que el registro no reemplaza la factura). */
@Component({
  selector: 'app-primer-ingreso',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    MatFormField,
    MatLabel,
    MatError,
    MatInput,
    MatButton,
    MatCheckbox,
  ],
  template: `
    <main class="tarjeta-acceso">
      <h1>Antes de empezar</h1>
      @if (necesitaClave()) {
        <section aria-labelledby="titulo-clave">
          <h2 id="titulo-clave">1. Crea tu contraseña</h2>
          <form [formGroup]="formClave" (ngSubmit)="cambiarClave()" novalidate>
            <mat-form-field appearance="outline">
              <mat-label>Contraseña temporal</mat-label>
              <input
                matInput
                type="password"
                formControlName="actual"
                autocomplete="current-password"
              />
            </mat-form-field>
            <mat-form-field appearance="outline">
              <mat-label>Contraseña nueva</mat-label>
              <input matInput type="password" formControlName="nueva" autocomplete="new-password" />
              <mat-error>Mínimo 8 caracteres</mat-error>
            </mat-form-field>
            <p class="ayuda" aria-live="polite">
              Seguridad: {{ etiquetaFuerza() }}. Usa al menos 8 caracteres; mejor si mezclas letras,
              números y símbolos.
            </p>
            <mat-form-field appearance="outline">
              <mat-label>Repite la contraseña nueva</mat-label>
              <input
                matInput
                type="password"
                formControlName="repetir"
                autocomplete="new-password"
              />
            </mat-form-field>
            @if (formClave.hasError('noCoinciden') && formClave.controls.repetir.touched) {
              <p class="error" role="alert">Las contraseñas no coinciden.</p>
            }
            @if (errorClave()) {
              <p class="error" role="alert">{{ errorClave() }}</p>
            }
            <button mat-flat-button type="submit" [disabled]="enviando()">
              Guardar contraseña
            </button>
          </form>
        </section>
      }
      @if (!necesitaClave() && necesitaTerminos()) {
        <section aria-labelledby="titulo-terminos">
          <h2 id="titulo-terminos">
            {{ necesitaClaveYaHecha() ? '2. ' : '' }}Términos y privacidad
          </h2>
          <p>
            Para usar la app debes aceptar los términos y condiciones y la política de privacidad.
          </p>
          <mat-checkbox [checked]="terminos()" (change)="terminos.set($event.checked)"
            >Acepto los términos y condiciones y la política de privacidad</mat-checkbox
          >
          @if (aviso(); as a) {
            <p class="aviso">{{ a.texto }}</p>
            <mat-checkbox [checked]="avisoAceptado()" (change)="avisoAceptado.set($event.checked)"
              >Entiendo que el registro de ventas no reemplaza la factura</mat-checkbox
            >
          }
          @if (errorTerminos()) {
            <p class="error" role="alert">{{ errorTerminos() }}</p>
          }
          <button
            mat-flat-button
            type="button"
            [disabled]="!puedeAceptar() || enviando()"
            (click)="aceptar()"
          >
            Continuar
          </button>
        </section>
      }
    </main>
  `,
})
export class PrimerIngreso {
  private readonly sesion = inject(Sesion);
  private readonly router = inject(Router);
  private readonly identidad = inject(ApiIdentidad);
  private readonly plataforma = inject(ApiPlataforma);

  protected readonly necesitaClave = computed(() => this.sesion.yo()?.claveTemporal === true);
  protected readonly necesitaTerminos = computed(
    () => this.sesion.yo()?.terminosPendientes === true,
  );
  protected readonly necesitaClaveYaHecha = signal(false);
  protected readonly enviando = signal(false);
  protected readonly errorClave = signal<string | null>(null);
  protected readonly errorTerminos = signal<string | null>(null);
  protected readonly terminos = signal(false);
  protected readonly avisoAceptado = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);
  private readonly claveNueva = signal('');

  protected readonly formClave = inject(FormBuilder).nonNullable.group(
    {
      actual: ['', Validators.required],
      nueva: ['', [Validators.required, Validators.minLength(8)]],
      repetir: ['', Validators.required],
    },
    { validators: coinciden('nueva', 'repetir') },
  );
  protected readonly etiquetaFuerza = computed(
    () => ['muy corta', 'regular', 'buena', 'fuerte'][fuerza(this.claveNueva())],
  );
  protected readonly puedeAceptar = computed(
    () => this.terminos() && (this.aviso() === null || this.avisoAceptado()),
  );

  constructor() {
    this.formClave.controls.nueva.valueChanges.subscribe((v) => this.claveNueva.set(v));
    void this.cargarAviso();
  }

  private async cargarAviso(): Promise<void> {
    // solo el dueño acepta el aviso de factura (RF-37); a los demás el servidor responde 403 y simplemente no se muestra
    if (!this.sesion.esDueno()) {
      return;
    }
    try {
      const a = await this.plataforma.invoke(duenoAviso);
      this.aviso.set(a.aceptado ? null : a);
    } catch {
      this.aviso.set(null);
    }
  }

  protected async cambiarClave(): Promise<void> {
    this.formClave.markAllAsTouched();
    if (this.formClave.invalid || this.enviando()) {
      return;
    }
    this.enviando.set(true);
    this.errorClave.set(null);
    try {
      const v = this.formClave.getRawValue();
      await this.identidad.invoke(cuentaCambiarClave, {
        body: { claveActual: v.actual, claveNueva: v.nueva },
      });
      this.necesitaClaveYaHecha.set(true);
      await this.sesion.cargar();
      await this.seguirSiTerminado();
    } catch (e) {
      this.errorClave.set(mensajeDe(e));
    } finally {
      this.enviando.set(false);
    }
  }

  protected async aceptar(): Promise<void> {
    this.enviando.set(true);
    this.errorTerminos.set(null);
    try {
      await this.identidad.invoke(cuentaAceptarTerminos);
      if (this.aviso() !== null) {
        await this.plataforma.invoke(duenoAceptar);
      }
      await this.sesion.cargar();
      await this.seguirSiTerminado();
    } catch (e) {
      this.errorTerminos.set(mensajeDe(e));
    } finally {
      this.enviando.set(false);
    }
  }

  private async seguirSiTerminado(): Promise<void> {
    if (!this.sesion.primerIngresoPendiente()) {
      await this.router.navigateByUrl('/');
    }
  }
}
