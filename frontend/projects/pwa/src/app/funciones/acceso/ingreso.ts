import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatFormField, MatLabel, MatError } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { mensajeDe } from '../../nucleo/errores';
import { Sesion } from '../../nucleo/sesion';

/** FE-01: ingreso con correo y contraseña. Los errores son genéricos; el bloqueo temporal se explica con el mensaje del servidor. */
@Component({
  selector: 'app-ingreso',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, MatFormField, MatLabel, MatError, MatInput, MatButton, RouterLink],
  template: `
    <main class="tarjeta-acceso">
      <h1>Ingresa a tu negocio</h1>
      @if (sesionVencida) {
        <p class="aviso" role="status">Tu sesión terminó. Ingresa de nuevo.</p>
      }
      <form [formGroup]="form" (ngSubmit)="ingresar()" novalidate>
        <mat-form-field appearance="outline">
          <mat-label>Correo</mat-label>
          <input
            matInput
            type="email"
            formControlName="correo"
            autocomplete="username"
            inputmode="email"
          />
          @if (form.controls.correo.touched && form.controls.correo.invalid) {
            <mat-error>Escribe tu correo</mat-error>
          }
        </mat-form-field>
        <mat-form-field appearance="outline">
          <mat-label>Contraseña</mat-label>
          <input matInput type="password" formControlName="clave" autocomplete="current-password" />
          @if (form.controls.clave.touched && form.controls.clave.invalid) {
            <mat-error>Escribe tu contraseña</mat-error>
          }
        </mat-form-field>
        @if (error()) {
          <p class="error" role="alert">{{ error() }}</p>
        }
        <button mat-flat-button type="submit" [disabled]="enviando()">
          {{ enviando() ? 'Ingresando…' : 'Ingresar' }}
        </button>
      </form>
      <a routerLink="/recuperar">Olvidé mi contraseña</a>
    </main>
  `,
})
export class Ingreso {
  private readonly sesion = inject(Sesion);
  private readonly router = inject(Router);
  protected readonly sesionVencida =
    inject(ActivatedRoute).snapshot.queryParamMap.get('motivo') === 'sesion';
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    correo: ['', [Validators.required, Validators.email]],
    clave: ['', Validators.required],
  });

  protected async ingresar(): Promise<void> {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.enviando()) {
      return;
    }
    this.enviando.set(true);
    this.error.set(null);
    try {
      const { correo, clave } = this.form.getRawValue();
      await this.sesion.ingresar(correo.trim(), clave);
      // las guardas llevan al primer ingreso, al bloqueo o al panel según corresponda
      await this.router.navigateByUrl('/');
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.enviando.set(false);
    }
  }
}
