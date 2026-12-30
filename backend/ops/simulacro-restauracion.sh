#!/usr/bin/env bash
# Simulacro de restauración (RNF-07): respalda la base, la restaura en otra base descartable y comprueba que los datos
# y las invariantes del kárdex sobreviven. Este simulacro cubre el respaldo LÓGICO (pg_dump). La recuperación a un punto en el
# tiempo con archivado de WAL se ensaya en el entorno gestionado (RDS: restaurar a un instante) y se registra aparte.
#
# Uso:  PGHOST=localhost PGPORT=5432 PGUSER=postgres ./simulacro-restauracion.sh <base_origen> [esquema_inventario]
set -euo pipefail

ORIGEN="${1:?Indica la base de origen}"
ESQUEMA="${2:-inventario}"
DESTINO="${ORIGEN}_simulacro_$(date +%Y%m%d%H%M%S)"
DIR="$(mktemp -d)"
trap 'psql -qd postgres -c "DROP DATABASE IF EXISTS \"'"$DESTINO"'\"" >/dev/null 2>&1 || true; rm -rf "$DIR"' EXIT

inicio=$(date +%s)
echo ">> Respaldo de $ORIGEN"
pg_dump --format=custom --no-owner --no-privileges --file "$DIR/respaldo.dump" "$ORIGEN"
echo "   $(du -h "$DIR/respaldo.dump" | cut -f1) en $(( $(date +%s) - inicio )) s"

echo ">> Restauración en $DESTINO"
psql -qd postgres -c "CREATE DATABASE \"$DESTINO\""
psql -qd "$DESTINO" -c "CREATE EXTENSION IF NOT EXISTS pg_trgm" 2>/dev/null || true
pg_restore --no-owner --no-privileges --exit-on-error --dbname "$DESTINO" "$DIR/respaldo.dump" 2>"$DIR/restauracion.log" || {
  # Las extensiones ya creadas dan avisos benignos; cualquier otra cosa se muestra.
  grep -v "already exists" "$DIR/restauracion.log" && { echo "FALLÓ la restauración"; exit 1; }
}

echo ">> Comparación de filas por tabla"
consulta="SELECT table_schema || '.' || table_name FROM information_schema.tables WHERE table_type='BASE TABLE' AND table_schema NOT IN ('pg_catalog','information_schema','public') ORDER BY 1"
diferencias=0
while read -r tabla; do
  a=$(psql -Atqd "$ORIGEN" -c "SELECT count(*) FROM $tabla")
  b=$(psql -Atqd "$DESTINO" -c "SELECT count(*) FROM $tabla")
  if [ "$a" != "$b" ]; then echo "   DIFERENCIA en $tabla: origen=$a restaurada=$b"; diferencias=$((diferencias + 1)); fi
done < <(psql -Atqd "$ORIGEN" -c "$consulta")
[ "$diferencias" -eq 0 ] || { echo "FALLÓ: $diferencias tablas distintas"; exit 1; }
echo "   todas las tablas tienen las mismas filas"

if psql -Atqd "$DESTINO" -c "SELECT 1 FROM information_schema.tables WHERE table_schema='$ESQUEMA' AND table_name='movimiento_kardex'" | grep -q 1; then
  echo ">> Invariante del kárdex en la base restaurada (saldo = suma de movimientos, por producto, local y lote)"
  malos=$(psql -Atqd "$DESTINO" -c "
    SELECT count(*) FROM (
      SELECT s.negocio_id, s.producto_id, s.local_id, s.lote_id, s.cantidad,
             coalesce((SELECT sum(m.cantidad) FROM $ESQUEMA.movimiento_kardex m WHERE m.negocio_id = s.negocio_id AND m.producto_id = s.producto_id AND m.local_id = s.local_id AND m.lote_id = s.lote_id), 0) AS suma
      FROM $ESQUEMA.saldo s) x WHERE x.cantidad <> x.suma")
  [ "$malos" -eq 0 ] || { echo "FALLÓ: $malos saldos no cuadran con el kárdex"; exit 1; }
  echo "   todos los saldos cuadran"
fi
echo "OK: simulacro completado en $(( $(date +%s) - inicio )) s (objetivo de pérdida máxima: 1 hora, RNF-07)"
