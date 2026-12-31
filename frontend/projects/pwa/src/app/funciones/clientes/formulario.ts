import { ChangeDetectionStrategy, Component, inject, input, OnInit, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { Router, RouterLink } from '@angular/router';
import { Api } from '@stockapp/api-client/inventario-negocio/api';
import {
  ventasActivarCliente,
  ventasCliente,
  ventasCrearCliente,
  ventasDesactivarCliente,
  ventasEditarCliente,
} from '@stockapp/api-client/inventario-negocio/functions';
import { Cliente } from '@stockapp/api-client/inventario-negocio/models/cliente';
import { Dinero } from '../../nucleo/dinero';
import { ErrorApi, mensajeDe } from '../../nucleo/errores';
import { PuedeDirective } from '../../nucleo/puede.directive';
import { horaLocal } from '../historial/fechas';

/** Crear o editar un cliente, ver sus compras y desactivarlo (FE-60 a FE-63). */
@Component({
  selector: 'app-cliente-formulario',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, MatButton, RouterLink, PuedeDirective],
  template: `
    <main class="pagina">
      <a routerLink="/clientes">← Clientes</a>
      <h1>{{ id() ? 'Cliente' : 'Nuevo cliente' }}</h1>
      <form [formGroup]="form" (ngSubmit)="guardar()" novalidate>
        <label for="nombre">Nombre</label>
        <input id="nombre" formControlName="nombre" autocomplete="off" />
        @if (visto('nombre')) {
          <p class="error">Escribe el nombre del cliente.</p>
        }
        <label for="tipo">Tipo de identificación</label>
        <select id="tipo" formControlName="tipoIdentificacion">
          <option value="">Sin identificación</option>
          <option value="CEDULA">Cédula</option>
          <option value="RUC">RUC</option>
          <option value="PASAPORTE">Pasaporte</option>
        </select>
        @if (form.value.tipoIdentificacion) {
          <label for="identificacion">Identificación</label>
          <input
            id="identificacion"
            formControlName="identificacion"
            autocomplete="off"
            inputmode="numeric"
          />
          @if (visto('identificacion')) {
            <p class="error">Escribe la identificación.</p>
          }
        }
        <label for="correo">Correo (opcional)</label>
        <input
          id="correo"
          type="email"
          formControlName="correo"
          autocomplete="off"
          inputmode="email"
        />
        @if (visto('correo')) {
          <p class="error">Revisa el correo.</p>
        }
        <label for="telefono">Teléfono (opcional)</label>
        <input id="telefono" type="tel" formControlName="telefono" autocomplete="off" />
        <label for="direccion">Dirección (opcional)</label>
        <input id="direccion" formControlName="direccion" autocomplete="off" />
        @if (error()) {
          <p class="error" role="alert">{{ error() }}</p>
        }
        <div class="acciones">
          <button mat-flat-button type="submit" [disabled]="guardando()">
            {{ guardando() ? 'Guardando…' : 'Guardar' }}
          </button>
          <a mat-button routerLink="/clientes">Cancelar</a>
        </div>
      </form>

      @if (cliente(); as c) {
        <ng-container *puede="'DESACTIVAR_CLIENTES'">
          <button mat-stroked-button type="button" (click)="cambiarEstado(c)">
            {{ c.activo ? 'Desactivar cliente' : 'Reactivar cliente' }}
          </button>
        </ng-container>
        <h2>Compras</h2>
        @if ((c.ventas ?? []).length === 0) {
          <p class="vacio">Todavía no tiene compras.</p>
        }
        <ul class="tabla" aria-label="Compras del cliente">
          @for (v of c.ventas; track v.id) {
            <li [class.anulada]="v.anulada">
              <a [routerLink]="['/ventas', v.id]">
                <strong>N.º {{ v.numero }} · {{ dinero(v.total) }}</strong>
                <span>{{ hora(v.fecha) }}</span>
              </a>
            </li>
          }
        </ul>
      }
    </main>
  `,
})
export class ClienteFormulario implements OnInit {
  readonly id = input<string>();
  private readonly api = inject(Api);
  private readonly router = inject(Router);
  protected readonly cliente = signal<Cliente | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly guardando = signal(false);
  protected hora = horaLocal;

  protected readonly form = inject(FormBuilder).nonNullable.group({
    nombre: ['', Validators.required],
    tipoIdentificacion: [''],
    identificacion: [''],
    correo: ['', Validators.email],
    telefono: [''],
    direccion: [''],
  });

  protected dinero(n: number | undefined): string {
    return Dinero.desdeApi(n).formatear();
  }

  protected visto(campo: string): boolean {
    const c = this.form.get(campo)!;
    return c.invalid && (c.touched || c.dirty);
  }

  async ngOnInit(): Promise<void> {
    const id = Number(this.id());
    if (!id) {
      return;
    }
    try {
      const c = await this.api.invoke(ventasCliente, { id });
      this.cliente.set(c);
      this.form.patchValue({
        nombre: c.nombre ?? '',
        tipoIdentificacion: c.tipoIdentificacion ?? '',
        identificacion: c.identificacion ?? '',
        correo: c.correo ?? '',
        telefono: c.telefono ?? '',
        direccion: c.direccion ?? '',
      });
    } catch (e) {
      this.error.set(mensajeDe(e));
    }
  }

  protected async guardar(): Promise<void> {
    const v = this.form.getRawValue();
    if (v.tipoIdentificacion && v.identificacion.trim() === '') {
      this.form.controls.identificacion.setErrors({ required: true });
      this.form.controls.identificacion.markAsTouched();
    }
    this.form.markAllAsTouched();
    if (this.form.invalid || this.guardando()) {
      return;
    }
    const vacio = (s: string) => (s.trim() === '' ? undefined : s.trim());
    const body = {
      nombre: v.nombre.trim(),
      tipoIdentificacion: vacio(v.tipoIdentificacion),
      identificacion: v.tipoIdentificacion ? vacio(v.identificacion) : undefined,
      correo: vacio(v.correo),
      telefono: vacio(v.telefono),
      direccion: vacio(v.direccion),
    };
    this.guardando.set(true);
    this.error.set(null);
    try {
      const id = Number(this.id());
      if (id) {
        await this.api.invoke(ventasEditarCliente, { id, body });
      } else {
        await this.api.invoke(ventasCrearCliente, { body });
      }
      await this.router.navigateByUrl('/clientes');
    } catch (e) {
      this.error.set(
        e instanceof ErrorApi && e.code === 'RUC_INVALIDO'
          ? 'El RUC no es válido. Revísalo.'
          : e instanceof ErrorApi && e.code === 'CODIGO_DUPLICADO'
            ? 'Ya existe un cliente con esa identificación.'
            : mensajeDe(e),
      );
    } finally {
      this.guardando.set(false);
    }
  }

  protected async cambiarEstado(c: Cliente): Promise<void> {
    this.error.set(null);
    try {
      this.cliente.set(
        c.activo
          ? await this.api.invoke(ventasDesactivarCliente, { id: c.id! })
          : await this.api.invoke(ventasActivarCliente, { id: c.id! }),
      );
    } catch (e) {
      this.error.set(mensajeDe(e));
    }
  }
}
