# Backend — microservicios (hito 1: cimientos)

Requisitos y decisiones: [`../docs/requerimientos-backend.md`](../docs/requerimientos-backend.md).
Nombres de paquete y artefactos (`ec.stockapp`, `stock-app-*`) son provisionales.

## Módulos

| Módulo | Contenido |
|---|---|
| `contratos` | Sobre de eventos y tipos de evento compartidos |
| `kernel` | Dinero y cantidad (2 decimales, HALF_UP), reloj de Ecuador, errores, catálogo de permisos, token interno (ES256), validadores de RUC y cédula |
| `kernel-web` | Filtro de correlación, filtro del token interno, `@RequierePermiso`, errores `problem+json` |
| `kernel-datos` | Aislamiento por negocio con Hibernate `@TenantId`, bandeja de salida (outbox), consumidor idempotente |
| `gateway`, `identidad-acceso`, `plataforma`, `inventario-ventas`, `auditoria-notificaciones` | Cascarones de servicio (arrancan, migran su esquema y exponen salud) |

Las migraciones comunes están en `kernel-datos/src/main/resources/db/kernel` (V1–V99). Las de cada servicio
empiezan en V100 y viven en `db/migration`.

## Compilar y probar

Requiere JDK 25 y Maven 3.9+.

```bash
mvn verify
```

Las pruebas de integración usan Testcontainers (necesita Docker). Sin Docker, apunta a un PostgreSQL local vacío:

```bash
STOCKAPP_TEST_DB_URL=jdbc:postgresql://localhost:5432/stockapp_test \
STOCKAPP_TEST_DB_USER=postgres STOCKAPP_TEST_DB_PASSWORD=postgres mvn verify
```

## Desarrollo local

```bash
docker compose up -d     # PostgreSQL, RabbitMQ, MinIO, Mailpit
```

`infra/db/01-esquemas-y-roles.sql` crea un esquema por servicio y los roles `<svc>_migraciones` y `<svc>_app`.

## Reglas que ya están en el código

- **Aislamiento por negocio (solo aplicación, sin RLS):** `EntidadDeNegocio` usa `@TenantId` con el negocio del
  token interno. Sin negocio en el contexto no se ve nada y toda tabla de negocio debe llevar
  `CHECK (negocio_id > 0)`. Las consultas SQL propias reciben `negocio_id` como primer parámetro.
- **Eventos:** se registran en `evento_salida` dentro de la transacción del cambio; el relevo los publica al menos
  una vez; los consumidores usan `ConsumidorIdempotente`.
- **Token interno:** el gateway firma (ES256, 30–60 s); los servicios verifican con la clave pública y rechazan
  negocios que no estén activos.

## Siguiente: hito 2

Gateway real (sesión por cookie, introspección sin caché, token interno, CSRF, versión mínima del cliente) e
`identidad-acceso` (cuentas, roles, permisos, TOTP del administrador).
