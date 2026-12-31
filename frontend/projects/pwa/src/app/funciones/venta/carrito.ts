import { computed, Injectable, signal } from '@angular/core';
import { Cantidad, Dinero } from '../../nucleo/dinero';

export interface LineaCarrito {
  /** Identifica la línea: el mismo producto y presentación se acumulan en una sola. */
  clave: string;
  productoId: number;
  presentacionId: number | null;
  nombre: string;
  presentacion: string | null;
  precioSinIva: Dinero;
  tarifaPorcentaje: number;
  cantidad: Cantidad;
  descuentoTipo: 'PORCENTAJE' | 'MONTO' | null;
  descuentoValor: string;
  /** Mensaje del servidor para esta línea (por ejemplo, stock insuficiente). */
  problema?: string;
}

export interface ClienteElegido {
  id: number;
  nombre: string;
}

export interface TotalesLinea {
  bruto: Dinero;
  descuento: Dinero;
  base: Dinero;
  iva: Dinero;
  total: Dinero;
}

/** Mismo cálculo que el servidor (`CalculoVenta`): lo que se muestra debe coincidir con lo que se cobra. */
export function totalesDeLinea(l: LineaCarrito): TotalesLinea {
  const bruto = l.precioSinIva.por(l.cantidad);
  let descuento = Dinero.CERO;
  if (l.descuentoTipo && l.descuentoValor.trim() !== '') {
    if (l.descuentoTipo === 'PORCENTAJE') {
      const p = Number(l.descuentoValor.replace(',', '.'));
      descuento = Number.isFinite(p) && p >= 0 && p <= 100 ? bruto.porcentaje(p) : Dinero.CERO;
    } else {
      const m = Dinero.desdeTexto(l.descuentoValor);
      descuento = m && !bruto.esMenorQue(m) ? m : Dinero.CERO;
    }
  }
  const base = bruto.menos(descuento);
  const iva = base.porcentaje(l.tarifaPorcentaje);
  return { bruto, descuento, base, iva, total: base.mas(iva) };
}

export function descuentoValido(l: LineaCarrito): boolean {
  if (!l.descuentoTipo || l.descuentoValor.trim() === '') {
    return true;
  }
  const bruto = l.precioSinIva.por(l.cantidad);
  if (l.descuentoTipo === 'PORCENTAJE') {
    const p = Number(l.descuentoValor.replace(',', '.'));
    return Number.isFinite(p) && p >= 0 && p <= 100;
  }
  const m = Dinero.desdeTexto(l.descuentoValor);
  return m !== null && !bruto.esMenorQue(m);
}

export interface NuevaLinea {
  productoId: number;
  presentacionId: number | null;
  nombre: string;
  presentacion: string | null;
  precioSinIva: Dinero;
  tarifaPorcentaje: number;
  cantidad?: Cantidad;
}

/** La venta en curso: líneas, totales y el identificador de operación que hace seguro reintentar (FE-20 a FE-28). */
@Injectable({ providedIn: 'root' })
export class Carrito {
  readonly lineas = signal<LineaCarrito[]>([]);
  /** Cliente de la venta; sin él, la venta es a consumidor final. */
  readonly cliente = signal<ClienteElegido | null>(null);
  /** Se conserva hasta que la venta se registra: reintentar la misma venta nunca la duplica. */
  readonly operacionId = signal<string>(crypto.randomUUID());

  readonly totales = computed(() => {
    let subtotal = Dinero.CERO;
    let descuento = Dinero.CERO;
    let iva = Dinero.CERO;
    let total = Dinero.CERO;
    for (const l of this.lineas()) {
      const t = totalesDeLinea(l);
      subtotal = subtotal.mas(t.bruto);
      descuento = descuento.mas(t.descuento);
      iva = iva.mas(t.iva);
      total = total.mas(t.total);
    }
    return { subtotal, descuento, iva, total };
  });

  readonly vacio = computed(() => this.lineas().length === 0);
  readonly valido = computed(() => !this.vacio() && this.lineas().every(descuentoValido));

  agregar(n: NuevaLinea): void {
    const clave = `${n.productoId}:${n.presentacionId ?? 0}`;
    const sumar = n.cantidad ?? Cantidad.desdeApi(1);
    this.lineas.update((ls) => {
      const existente = ls.find((l) => l.clave === clave);
      if (existente) {
        return ls.map((l) =>
          l.clave === clave ? { ...l, cantidad: l.cantidad.mas(sumar), problema: undefined } : l,
        );
      }
      return [...ls, { ...n, clave, cantidad: sumar, descuentoTipo: null, descuentoValor: '' }];
    });
  }

  cambiarCantidad(clave: string, cantidad: Cantidad): void {
    this.actualizar(clave, { cantidad, problema: undefined });
  }

  /** Resta una unidad; si queda en cero, quita la línea. */
  restar(clave: string): void {
    const l = this.lineas().find((x) => x.clave === clave);
    if (!l) {
      return;
    }
    const resto = l.cantidad.menos(Cantidad.desdeApi(1));
    if (resto.esMayorQue(Cantidad.CERO)) {
      this.cambiarCantidad(clave, resto);
    } else {
      this.quitar(clave);
    }
  }

  descuento(clave: string, tipo: 'PORCENTAJE' | 'MONTO' | null, valor: string): void {
    this.actualizar(clave, { descuentoTipo: tipo, descuentoValor: valor });
  }

  marcarProblema(productoId: number, mensaje: string): void {
    this.lineas.update((ls) =>
      ls.map((l) => (l.productoId === productoId ? { ...l, problema: mensaje } : l)),
    );
  }

  quitar(clave: string): void {
    this.lineas.update((ls) => ls.filter((l) => l.clave !== clave));
  }

  /** Venta registrada o descartada: se empieza otra con un identificador nuevo. */
  vaciar(): void {
    this.lineas.set([]);
    this.cliente.set(null);
    this.operacionId.set(crypto.randomUUID());
  }

  private actualizar(clave: string, cambios: Partial<LineaCarrito>): void {
    this.lineas.update((ls) => ls.map((l) => (l.clave === clave ? { ...l, ...cambios } : l)));
  }
}
