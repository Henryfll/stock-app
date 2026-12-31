import Decimal from 'decimal.js';

/**
 * Dinero y cantidades nunca son `number` dentro de la app (sección 2 de los requerimientos de la PWA).
 * El API envía números JSON de hasta 14 dígitos (numeric(14,2) o (14,3)), que caben sin pérdida en un `number`;
 * por eso se leen pasando por texto y desde ahí todo el cálculo es decimal exacto.
 */
export class Dinero {
  static readonly CERO = new Dinero(new Decimal(0));

  private constructor(private readonly valor: Decimal) {}

  static desdeApi(n: number | string | null | undefined): Dinero {
    return n === null || n === undefined || n === ''
      ? Dinero.CERO
      : new Dinero(new Decimal(String(n)).toDecimalPlaces(2, Decimal.ROUND_HALF_UP));
  }

  /** Lo que escribe el usuario: acepta coma o punto decimal; devuelve `null` si no es un valor válido. */
  static desdeTexto(texto: string): Dinero | null {
    const limpio = texto.trim().replace(',', '.');
    if (!/^\d+(\.\d{1,2})?$/.test(limpio)) {
      return null;
    }
    return new Dinero(new Decimal(limpio));
  }

  mas(otro: Dinero): Dinero {
    return new Dinero(this.valor.plus(otro.valor));
  }

  menos(otro: Dinero): Dinero {
    return new Dinero(this.valor.minus(otro.valor));
  }

  por(cantidad: Cantidad): Dinero {
    return new Dinero(
      this.valor.times(cantidad.decimal()).toDecimalPlaces(2, Decimal.ROUND_HALF_UP),
    );
  }

  /** Porcentaje sobre el valor (por ejemplo, IVA 15). */
  porcentaje(porcentaje: number | string): Dinero {
    return new Dinero(
      this.valor
        .times(new Decimal(String(porcentaje)))
        .div(100)
        .toDecimalPlaces(2, Decimal.ROUND_HALF_UP),
    );
  }

  esMenorQue(otro: Dinero): boolean {
    return this.valor.lessThan(otro.valor);
  }

  esCero(): boolean {
    return this.valor.isZero();
  }

  /** Para enviar al API. */
  aApi(): number {
    return this.valor.toNumber();
  }

  /** «$1.234,50» en es-EC. */
  formatear(): string {
    const [entero, decimales] = this.valor.abs().toFixed(2).split('.');
    const miles = entero.replace(/\B(?=(\d{3})+(?!\d))/g, '.');
    return `${this.valor.isNegative() ? '-' : ''}$${miles},${decimales}`;
  }

  toString(): string {
    return this.valor.toFixed(2);
  }
}

export class Cantidad {
  static readonly CERO = new Cantidad(new Decimal(0));

  private constructor(private readonly valor: Decimal) {}

  static desdeApi(n: number | string | null | undefined): Cantidad {
    return n === null || n === undefined || n === ''
      ? Cantidad.CERO
      : new Cantidad(new Decimal(String(n)).toDecimalPlaces(3, Decimal.ROUND_HALF_UP));
  }

  /** Hasta tres decimales, con coma o punto; debe ser mayor que cero. */
  static desdeTexto(texto: string): Cantidad | null {
    const limpio = texto.trim().replace(',', '.');
    if (!/^\d+(\.\d{1,3})?$/.test(limpio) || new Decimal(limpio).isZero()) {
      return null;
    }
    return new Cantidad(new Decimal(limpio));
  }

  mas(otra: Cantidad): Cantidad {
    return new Cantidad(this.valor.plus(otra.valor));
  }

  menos(otra: Cantidad): Cantidad {
    return new Cantidad(this.valor.minus(otra.valor));
  }

  esMayorQue(otra: Cantidad): boolean {
    return this.valor.greaterThan(otra.valor);
  }

  decimal(): Decimal {
    return this.valor;
  }

  aApi(): number {
    return this.valor.toNumber();
  }

  /** Sin ceros sobrantes: «2», «0,5», «1,25». */
  formatear(): string {
    return this.valor.toDecimalPlaces(3).toString().replace('.', ',');
  }
}
