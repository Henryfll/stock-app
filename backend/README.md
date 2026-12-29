# Backend — microservicios (hitos 1 a 3)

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

## Hito 2: gateway e identidad-acceso

- **Gateway** (Spring Cloud Gateway 5.1, WebFlux): ingreso y salida con cookie `HttpOnly`, introspección en cada
  petición sin caché, token interno firmado de 45 s, defensa CSRF (encabezado `X-App-Requested-By: stockapp` y
  `Origin` propio), versión mínima del cliente (`426 CLIENTE_DESACTUALIZADO`), límite de intentos por origen,
  rechazo de negocios suspendidos con datos de contacto y bloqueo de todo salvo cambio de clave y términos cuando
  están pendientes. Perfil `NEGOCIO` o `ADMIN` por variable (`GATEWAY_PERFIL`, `GATEWAY_PREFIJO_API`).
- **identidad-acceso:** cuentas con Argon2id, sesiones opacas (solo se guarda el hash), bloqueo de 15 minutos tras
  5 intentos con aviso a los dueños, recuperación de acceso con enlace de un solo uso, equipo, roles y permisos,
  dueños (siempre queda uno, también bajo concurrencia), registro de ingresos inalterable y copias locales de
  negocio y locales que se actualizan por eventos con versión.
- **Entre servicios:** `/internal/**` solo acepta token de servicio con audiencia y operaciones permitidas.

Claves de desarrollo (la privada solo al gateway, la pública a los servicios):

```bash
java -cp kernel/target/classes:<nimbus-jose-jwt.jar> ec.stockapp.kernel.seguridad.GenerarClaves
```

Pendiente de este hito: TOTP del administrador y su registro (hito 4, junto con `plataforma`); el consumo real de
eventos desde RabbitMQ (hoy se aplican por `/internal/referencias/**`, con la misma lógica idempotente).

## Hito 3: auditoria-notificaciones

- **Registro de acciones** (`registro_accion`) y **registro del administrador** (`registro_admin`): de solo
  inserción (disparadores y, con los roles reales, sin permiso de UPDATE/DELETE para `auditoria_app`), con un
  identificador de evento único para que un evento entregado dos veces no se duplique.
- **Consulta** `GET /api/v1/auditoria/acciones` con filtros de fecha, actor y acción; exige el permiso reservado
  `VER_REGISTRO_DE_ACCIONES` y toma el negocio del token interno, nunca de los parámetros.
- **Correos:** el evento solo encola; un proceso aparte envía por SMTP (Mailpit en local, SES por SMTP en AWS) con
  reintentos de 2, 4, 8 y 16 minutos y, al enviar o agotar intentos, borra los datos (pueden llevar un enlace con
  secreto). Las plantillas son texto plano y exigen todos sus datos.
- **Contrato de eventos** compartido en `contratos` (`ContratosDeDatos`): identidad prueba que lo que emite lo
  cumple y auditoría prueba que sus plantillas piden exactamente esos datos.
- El servicio recibe eventos por `POST /internal/eventos` (token de servicio, operación `eventos`), la misma lógica
  que usará el consumidor de RabbitMQ.

Pendiente: el transporte real por RabbitMQ (publicador del relevo y consumidores). No se pudo probar aquí por falta de
Docker; hasta entonces los eventos solo llegan por el puente HTTP.

## Siguiente: hito 4

`plataforma`: administradores con TOTP, catálogos globales, alta de negocios con su saga y registro del administrador.
