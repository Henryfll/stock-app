/**
 * Lector de códigos USB o Bluetooth: escribe como un teclado, muy rápido y termina con Enter (sección 5).
 * Acumula caracteres que llegan con menos de ~50 ms de diferencia y entrega el código al recibir Enter;
 * un teclado normal (más lento) nunca llega a completar un código.
 */
export class LectorExterno {
  private buffer = '';
  private ultimo = 0;

  constructor(
    private readonly alLeer: (codigo: string) => void,
    private readonly maxIntervaloMs = 50,
    private readonly minLongitud = 4,
  ) {}

  /** @returns `true` si la tecla es parte de una lectura en curso (para no escribirla en otro lado). */
  tecla(tecla: string, ahora: number): boolean {
    if (tecla === 'Enter') {
      const codigo = this.buffer;
      this.buffer = '';
      if (codigo.length >= this.minLongitud) {
        this.alLeer(codigo);
        return true;
      }
      return false;
    }
    if (tecla.length !== 1) {
      return false;
    }
    if (ahora - this.ultimo > this.maxIntervaloMs) {
      this.buffer = '';
    }
    this.buffer += tecla;
    this.ultimo = ahora;
    return this.buffer.length > 1;
  }
}
