# Backend — microservicios (hitos 1 a 4)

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

## Hito 4: plataforma y administradores

- **Administradores** (BE-25): contraseña más TOTP (RFC 6238, probado con los vectores oficiales). El código no se
  reutiliza; el secreto se guarda cifrado (AES-GCM) y la base exige que todo administrador lo tenga. Se crean por
  script (`POST /internal/administradores`, devuelve la contraseña y el enlace TOTP una sola vez) y uno restablece al
  otro (`/admin/api/v1/administradores/{id}/restablecer`), nunca a sí mismo. La sesión dura 30 min de inactividad y
  12 h; el bloqueo es el mismo de los negocios (5 intentos, 15 min).
- **Reautenticación** (AD-06): `POST /admin/api/v1/auth/reautenticar` (contraseña + código nuevo) vale 5 minutos y
  viaja en el token interno. `@RequiereReautenticacion` la exige en baja, cambios de tarifa de IVA y restablecimiento
  de administradores; `@SoloAdministrador` cierra la superficie `/admin/api/**` a las cuentas de negocio.
- **Gateway del panel**: perfil `admin` (`SPRING_PROFILES_ACTIVE=admin`) con cookie `asid` y solo sus rutas; la
  cookie de la PWA no sirve en el panel ni al revés.
- **Plataforma**:
  - *Alta* de un negocio como saga (validación del RUC, correo del dueño en identidad, primer local, activación) con
    avance por paso, reintento y RUC liberado si el alta falla. La contraseña temporal sale una sola vez, en la
    respuesta del alta; no se guarda en ninguna tabla, evento ni registro.
  - *Ciclo de vida*: suspender, reactivar y dar de baja (confirmando el RUC). El cambio, su registro y su evento van
    en una transacción; después se espera la confirmación de identidad y repetir la acción solo reintenta esa
    confirmación.
  - *Catálogos globales*: tarifas de IVA (con reemplazante obligatoria), formas de pago, tipos de negocio con sus
    categorías y contacto de soporte; vienen precargados y cada cambio sube la versión y se publica completo.
  - *Registro del administrador*: de solo inserción (disparador y rol sin permiso) y escrito junto al cambio.
  - Búsqueda sin distinguir mayúsculas ni tildes por nombre, RUC, dueño y estado, con paginación y orden.
- **Claves por servicio**: cada servicio que llama a otro firma con su propia clave (`stockapp.seguridad.token-interno.claves-servicio.<origen>`);
  firmar con la clave de otro no suplanta el origen. Identidad conoce la de plataforma; auditoría, las de identidad y plataforma.
- Los errores de ruta o método inexistente ahora son 404/405, no 500.

Pendiente de plataforma: trámites de soporte con verificación (BE-22: reemplazo de dueño, corrección del RUC,
contraseñas temporales de recuperación), solicitudes de baja de los dueños, vista previa del impacto de desactivar una
tarifa (necesita inventario) y listar o cerrar las propias sesiones del administrador. El paso 3 del alta (primer local
y categorías) queda `OMITIDO` hasta que `inventario-ventas` lo ofrezca en el hito 5.

## Probar el panel en local

```bash
# claves: gateway, plataforma y la de cifrado del TOTP
java -cp kernel/target/classes:<nimbus-jose-jwt.jar> ec.stockapp.kernel.seguridad.GenerarClaves
java -cp kernel/target/classes:<nimbus-jose-jwt.jar> ec.stockapp.kernel.seguridad.GenerarClaves --cifrado
```

Variables: identidad (`TOKEN_INTERNO_CLAVE_PUBLICA`, `PLATAFORMA_CLAVE_PUBLICA`, `TOTP_CLAVE_CIFRADO`), plataforma
(`TOKEN_INTERNO_CLAVE_PUBLICA`, `PLATAFORMA_CLAVE_PRIVADA`, `IDENTIDAD_URL`) y el gateway del panel
(`SPRING_PROFILES_ACTIVE=admin`, `GATEWAY_CLAVE_PRIVADA`, `IDENTIDAD_URL`, `PLATAFORMA_URL`).

## Siguiente: hito 5

`inventario-ventas`: catálogo (productos, categorías, presentaciones, códigos de barras) y el paso 3 del alta.
