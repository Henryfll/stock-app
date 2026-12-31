/** Fecha local del dispositivo como `AAAA-MM-DD` (no UTC: a las 20:00 en Ecuador ya es «mañana» en UTC). */
export function fechaLocal(d: Date = new Date()): string {
  const mes = String(d.getMonth() + 1).padStart(2, '0');
  const dia = String(d.getDate()).padStart(2, '0');
  return `${d.getFullYear()}-${mes}-${dia}`;
}

export function horaLocal(iso: string | undefined): string {
  return iso
    ? new Date(iso).toLocaleString('es-EC', { dateStyle: 'short', timeStyle: 'short' })
    : '';
}

export function sumarDias(d: Date, dias: number): Date {
  const r = new Date(d);
  r.setDate(r.getDate() + dias);
  return r;
}
