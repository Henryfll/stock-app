import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatError, MatFormField, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/gateway-auth/api';
import {
  authRecuperacionRestablecer,
  authRecuperacionSolicitar,
} from '@stockapp/api-client/gateway-auth/functions';
import { mensajeDe } from '../../nucleo/errores';
import { coinciden } from './primer-ingreso';

/** FE-03: pedir el enlace de recuperación. La respuesta es igual exista o no el correo (RF-47). */
@Component({
  selector: 'app-recuperar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, MatFormField, MatLabel, MatError, MatInput, MatButton, RouterLink],
  template: `
    <main class="tarjeta-acceso">
      <h1>Recupera tu acceso</h1>
      @if (enviado()) {
        <p class="aviso" role="status">
          Si el correo está registrado, te enviamos un enlace para crear una contraseña nueva. Vale
          1 hora y se usa una sola vez.
        </p>
      } @else {
        <form [formGroup]="form" (ngSubmit)="solicitar()" novalidate>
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
          @if (error()) {
            <p class="error" role="alert">{{ error() }}</p>
          }
          <button mat-flat-button type="submit" [disabled]="enviando()">Enviar enlace</button>
        </form>
      }
      <p class="ayuda">
        Si eres empleado, también puedes pedirle una contraseña nueva a tu dueño. Si eres dueño y no
        recibes el correo, contacta a soporte.
      </p>
      <a routerLink="/ingreso">Volver a ingresar</a>
    </main>
  `,
})
export class Recuperar {
  private readonly api = inject(Api);
  protected readonly enviado = signal(false);
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    correo: ['', [Validators.required, Validators.email]],
  });

  protected async solicitar(): Promise<void> {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.enviando()) {
      return;
    }
    this.enviando.set(true);
    this.error.set(null);
    try {
      await this.api.invoke(authRecuperacionSolicitar, {
        body: { correo: this.form.getRawValue().correo.trim() },
      });
      this.enviado.set(true);
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.enviando.set(false);
    }
  }
}

/** Fijar la contraseña nueva desde el enlace del correo (`/restablecer?token=…`). */
@Component({
  selector: 'app-restablecer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, MatFormField, MatLabel, MatError, MatInput, MatButton, RouterLink],
  template: `
    <main class="tarjeta-acceso">
      <h1>Crea tu contraseña nueva</h1>
      @if (listo()) {
        <p class="aviso" role="status">Tu contraseña cambió. Ya puedes ingresar.</p>
        <a routerLink="/ingreso">Ingresar</a>
      } @else if (!token) {
        <p class="error" role="alert">El enlace no es válido. Pide uno nuevo.</p>
        <a routerLink="/recuperar">Pedir otro enlace</a>
      } @else {
        <form [formGroup]="form" (ngSubmit)="restablecer()" novalidate>
          <mat-form-field appearance="outline">
            <mat-label>Contraseña nueva</mat-label>
            <input matInput type="password" formControlName="nueva" autocomplete="new-password" />
            <mat-error>Mínimo 8 caracteres</mat-error>
          </mat-form-field>
          <mat-form-field appearance="outline">
            <mat-label>Repite la contraseña</mat-label>
            <input matInput type="password" formControlName="repetir" autocomplete="new-password" />
          </mat-form-field>
          @if (form.hasError('noCoinciden') && form.controls.repetir.touched) {
            <p class="error" role="alert">Las contraseñas no coinciden.</p>
          }
          @if (error()) {
            <p class="error" role="alert">{{ error() }}</p>
          }
          <button mat-flat-button type="submit" [disabled]="enviando()">Guardar contraseña</button>
        </form>
      }
    </main>
  `,
})
export class Restablecer {
  private readonly api = inject(Api);
  protected readonly token = inject(ActivatedRoute).snapshot.queryParamMap.get('token');
  protected readonly listo = signal(false);
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly form = inject(FormBuilder).nonNullable.group(
    {
      nueva: ['', [Validators.required, Validators.minLength(8)]],
      repetir: ['', Validators.required],
    },
    { validators: coinciden('nueva', 'repetir') },
  );

  protected async restablecer(): Promise<void> {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.enviando() || !this.token) {
      return;
    }
    this.enviando.set(true);
    this.error.set(null);
    try {
      await this.api.invoke(authRecuperacionRestablecer, {
        body: { token: this.token, claveNueva: this.form.getRawValue().nueva },
      });
      this.listo.set(true);
    } catch (e) {
      this.error.set(mensajeDe(e));
    } finally {
      this.enviando.set(false);
    }
  }
}
