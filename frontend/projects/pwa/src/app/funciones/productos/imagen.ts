export const TIPOS_FOTO = ['image/jpeg', 'image/png', 'image/webp'];
export const MAX_FOTO = 2 * 1024 * 1024;
/** Por encima de este tamaño se reduce antes de subir: las fotos de celular pasan de 4 MB. */
const REDUCIR_DESDE = 1024 * 1024;
const LADO_MAXIMO = 1280;

/** @returns el motivo por el que no se puede usar el archivo, o `null` si es válido. */
export function validarFoto(archivo: { type: string; size: number }): string | null {
  return TIPOS_FOTO.includes(archivo.type) ? null : 'La foto debe ser JPEG, PNG o WebP.';
}

/**
 * Deja la foto lista para subir: si es pesada la reduce a un lado máximo de 1280 px en JPEG.
 * Si el navegador no puede reducirla y sigue pasando de 2 MB, devuelve el motivo.
 */
export async function prepararFoto(archivo: File): Promise<{ archivo: Blob } | { error: string }> {
  const invalido = validarFoto(archivo);
  if (invalido) {
    return { error: invalido };
  }
  if (archivo.size <= REDUCIR_DESDE) {
    return { archivo };
  }
  try {
    const bitmap = await createImageBitmap(archivo);
    const escala = Math.min(1, LADO_MAXIMO / Math.max(bitmap.width, bitmap.height));
    const lienzo = document.createElement('canvas');
    lienzo.width = Math.round(bitmap.width * escala);
    lienzo.height = Math.round(bitmap.height * escala);
    lienzo.getContext('2d')!.drawImage(bitmap, 0, 0, lienzo.width, lienzo.height);
    const blob = await new Promise<Blob | null>((r) => lienzo.toBlob(r, 'image/jpeg', 0.85));
    if (blob && blob.size <= MAX_FOTO) {
      return { archivo: blob };
    }
  } catch {
    // sin soporte para reducir: se decide por el tamaño original
  }
  return archivo.size <= MAX_FOTO
    ? { archivo }
    : { error: 'La foto pesa más de 2 MB y no se pudo reducir. Prueba con otra.' };
}
