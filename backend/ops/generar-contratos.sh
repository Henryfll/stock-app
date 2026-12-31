#!/usr/bin/env bash
# Regenera los contratos OpenAPI de contratos/openapi tras un cambio intencional de la API. Requiere la base de pruebas (STOCKAPP_TEST_DB_URL).
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -B verify -pl auditoria-notificaciones,identidad-acceso,plataforma,inventario-ventas -am \
  -Dtest=ContratoOpenApiIT -Dsurefire.failIfNoSpecifiedTests=false -DargLine="-Dstockapp.contrato.regenerar=true"
echo "Contratos actualizados en contratos/openapi: revisa el cambio y súbelo en el mismo commit que la API."
