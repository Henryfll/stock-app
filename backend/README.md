# Backend — microservicios (hitos 1 a 5)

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

## Hito 5: inventario-ventas, catálogo

- **Locales** (BE-30): crear, editar, desactivar y reactivar; el nombre es único sin importar mayúsculas y el código
  del SRI, si se da, tiene 3 dígitos. Cada cambio publica `LocalCreado/Actualizado/Desactivado` para que identidad
  limite a cada usuario a sus locales. Desactivar pregunta a `Existencias` si hay stock (regla 16).
- **Categorías y unidades** (BE-42): de un nivel; las siete unidades comunes se cargan en el alta y el negocio crea
  las suyas. Se desactivan, no se borran, y un producto conserva su categoría aunque se desactive.
- **Productos** (BE-40, 41, 46, 47): eliminación lógica, duplicado (copia ficha, IVA, precio, foto, lotes y
  presentaciones; no copia costo, stock ni códigos) y precio final con la tarifa vigente, redondeado al centavo.
  Los permisos se piden **por campo**: cambiar precio o tarifa exige `CAMBIAR_PRECIOS`; costo, `VER_COSTOS_Y_UTILIDAD`
  (sin él el campo ni viaja en la respuesta); lotes y mínimo, `DEFINIR_STOCK_MINIMO_Y_LOTES`. Editar con `version`
  evita que dos ediciones se pisen.
- **Presentaciones** (BE-42): equivalencia en unidad base, para compra y/o venta, con precio propio opcional (solo
  quien cambia precios) o el de la base por la equivalencia.
- **Códigos de barras** (BE-43, 45): únicos por negocio y para siempre —incluso de productos eliminados—, con un
  principal y los adicionales que se quieran; si no se da, se genera `P000123` por negocio. La base rechaza cambiar o
  borrar un código. `GET /api/v1/codigos/{codigo}` devuelve el ítem, cuántas unidades base representa y su precio.
- **Búsqueda** (BE-44): por nombre sin tildes ni mayúsculas (índice `pg_trgm`) o por código exacto, que va primero;
  con 2.000 productos responde muy por debajo de 1 s (lo comprueba una prueba).
- **Alta** (paso 3 de la saga): `POST /internal/altas` crea unidades, categorías del tipo de negocio y el primer
  local, de forma idempotente por `altaId`. Plataforma lo llama con `INVENTARIO_URL`; sin esa variable el paso queda
  `OMITIDO`.
- **Tarifas de IVA**: copia local alimentada por eventos de plataforma (versión más alta gana). Al dejar de regir una
  tarifa, sus productos pasan a la reemplazante con el mismo precio sin IVA en todos los negocios. Los catálogos
  sembrados en plataforma (V102) publican su evento al arrancar.
- **Puente de eventos** (nuevo, `kernel-datos`): mientras RabbitMQ no esté cableado, el relevo de la bandeja entrega
  cada evento por HTTP a los servicios configurados en `stockapp.eventos.puente.destinos`, con token firmado con la
  clave del servicio emisor. Se activa al definir la clave (`PLATAFORMA_CLAVE_PRIVADA`, `IDENTIDAD_CLAVE_PRIVADA`,
  `INVENTARIO_CLAVE_PRIVADA`); sin ella la bandeja solo acumula. Con él, auditoría ya recibe las acciones de
  negocio y de administrador, identidad recibe los locales e inventario las tarifas.
- **Gateway**: enruta `/api/v1/{locales,categorias,unidades,productos,presentaciones,codigos,tarifas-iva}` a inventario.

Probado de punta a punta con los seis procesos reales y los roles de base: alta desde el panel → primer local →
dueño entra a la PWA → crea un producto con presentación y escanea su código.

Pendiente del catálogo: foto (carga a S3, hito 8), aviso por correo al dueño cuando una tarifa de IVA es reemplazada
(falta la plantilla y el correo del dueño en inventario), vista previa de cuántos productos afecta desactivar una tarifa
(plataforma aún no consulta a inventario), y crear una categoría "al asignarla" en un solo paso (hoy son dos llamadas).
`Existencias` responde siempre "sin stock" hasta que el kárdex exista (hito 6).

## Hito 6: inventario y kárdex

`inventario-ventas` ahora lleva existencias (V101): `saldo` por local y lote, `producto_costo` (costo promedio), `documento`
/ `documento_linea` / `movimiento_kardex` (inalterables por trigger y sin UPDATE/DELETE para el rol de la app).

- **Idempotencia**: cada documento lleva `operacionId`; el primer `INSERT ... ON CONFLICT DO NOTHING` decide, y un reintento
  devuelve el documento original con el mismo 201. Un `operacionId` reutilizado en otro tipo de documento da 409.
- **Concurrencia**: el costo del producto se bloquea `FOR UPDATE` en cada movimiento y las líneas se procesan por `producto_id`
  ascendente; el descuento es un `UPDATE ... WHERE cantidad >= q`, así que no hay stock negativo ni sobreventa (probado con
  hilos reales). Un reintento ante `ConcurrencyFailureException`.
- **Costo promedio** (sección 6): entrada con costo pondera; sin costo no mueve el promedio y queda pendiente; el ajuste de costo
  (`POST /costos/completar`) sigue el ejemplo de la especificación (2,67). Los costos solo los ve y digita quien tiene
  `VER_COSTOS_Y_UTILIDAD`.
- **Lotes**: FEFO (vence primero, sin fecha al final) o lote elegido; los vencidos no se transfieren pero sí se dan de baja.
- **Rutas**: `/entradas`, `/bajas`, `/transferencias`, `/costos/completar`, `/kardex`, `/stock`, `/stock/productos/{id}`,
  `/stock-minimo`, `/lotes/vencimientos`, `/configuracion/aviso-caducidad`, `/conteos/**` (también en el gateway).
- **Conteos**: se comparan con el kárdex a la hora de corte; al aprobar se aplica la diferencia como `AJUSTE_CONTEO` y, si el
  ajuste dejaría el saldo actual en negativo, se rechaza pidiendo repetir ese ítem.
- **Revisión nocturna** (`RevisionDeSaldos`, 03:00 Ecuador, `stockapp.revision-saldos.cron`): compara saldos con kárdex y
  costo con saldos, deja el resultado en `revision_saldos`, el log y la métrica `stockapp.saldos.diferencias`. Nunca corrige.
- `Existencias` ya es real: con stock no se desactiva un local ni se elimina un producto.

Pendiente de este hito: evento `MovimientoRegistrado` (las devoluciones y anulaciones llegaron en el hito 7 y la carga con Excel en el 8).

## Hito 7: ventas, devoluciones, anulaciones y clientes

`inventario-ventas` (V102) suma ventas sobre el mismo motor del kárdex; todo el documento es una sola transacción.

- **Venta** (`POST /ventas`): varias líneas, presentación o lote opcionales, descuento por línea (`PORCENTAJE` o `MONTO`), cliente
  opcional y una forma de pago (copia local alimentada por `FormaPagoCambiada`). El IVA se calcula por línea sobre el valor ya
  descontado y se redondea al centavo (`CalculoVenta`, función pura con pruebas de propiedades); la tarifa aplicada, el precio y
  el costo quedan congelados en la línea. Sin costo, la utilidad es «no disponible» y no se suma.
- **Precio bajo el costo** (BE-73): sin `confirmaPrecioBajoCosto` la venta responde `409 PRECIO_BAJO_COSTO` y no guarda nada; el
  cliente repite confirmando.
- **Número consecutivo** por negocio (`contador_negocio`), tomado al final de la transacción: una venta fallida no consume número.
- **Anulación** (`POST /ventas/{id}/anular`): movimientos inversos (`revierte_id`) al costo congelado, sin tocar el promedio; la
  venta original no se modifica (se muestra «anulada» porque existe `venta_anulacion`). Una venta con devoluciones no se anula.
- **Devoluciones**: de cliente (`/devoluciones/clientes`), con o sin regreso al stock; sin regreso exige motivo y deja entrada +
  baja al costo de la venta (la merma queda en el kárdex); a proveedor (`/devoluciones/proveedores`). Las devoluciones parciales
  cierran exactamente lo vendido, sin centavos sueltos.
- **Consulta**: `GET /ventas` (cursor, filtros por local, fecha, vendedor, producto, cliente, número) y `GET /ventas/{id}`. Sin
  `VER_TODAS_LAS_VENTAS` solo se ven las propias; sin costos no se ven costo ni utilidad.
- **Panel** (`GET /panel`): ventas, anuladas, devuelto, neto, utilidad, valor del inventario y productos bajo el mínimo, por local y
  fecha (día calendario de Ecuador). Quien solo ve lo suyo, ve solo lo suyo de hoy.
- **Clientes** (`/clientes`): identificación validada (cédula, RUC, pasaporte) y única por negocio, búsqueda, historial y
  desactivación en lugar de borrado.
- Las tablas de venta y devolución son de solo inserción (triggers y sin UPDATE/DELETE para el rol de la app); devoluciones y
  anulaciones de una misma venta se serializan con un bloqueo consultivo.

Pendiente de este hito: el aviso «el registro no reemplaza la factura» ya sale en cada venta, pero la aceptación del dueño al
entrar por primera vez (BE-78, en `plataforma`) queda para el siguiente; tampoco se emite aún el evento `MovimientoRegistrado`.

## Hito 8: carga con Excel, descarga de datos y fotos

**Carga inicial con Excel** (`/api/v1/cargas`, permiso `CARGA_INICIAL_EXCEL`, en `inventario-ventas`):

- `GET /cargas/plantilla` baja el `.xlsx` con la hoja «Productos» (12 columnas de RF-20) y una hoja «Ayuda» con las tarifas, unidades, locales y categorías del negocio.
- `POST /cargas` (multipart, campo `archivo`) **valida sin guardar nada** y devuelve el resultado fila por fila (errores, avisos, producto nuevo o existente, stock por cargar o «ya cargado»); queda un registro en `carga_excel`.
- `POST /cargas/{id}/confirmar` aplica todo o nada en una transacción y es idempotente: confirmar otra vez devuelve el mismo resultado. Una carga con errores no se confirma.
- La clave del producto es su código principal. Un producto existente no se modifica. El stock inicial entra al kárdex una sola vez por producto, local y lote (`stock_inicial` es de solo inserción): subir el mismo archivo no duplica nada y una cantidad distinta en una fila ya cargada se ignora y se marca «ya cargado».
- Categorías que no existen se crean y se informan. Tarifa en blanco = la más usada del negocio. Sin permiso de costos, la columna de costo se ignora con un aviso. Producto con lotes y lote en blanco usa el lote `INICIAL` (fijo, para que repetir la carga sea idempotente).
- El archivo se lee en streaming (POI SAX), se verifica por sus bytes (no por el nombre), máximo 5 MB y 5.000 filas.

**Descarga de datos** (RF-45, solo el dueño, en `plataforma`): `POST /api/v1/exportaciones` crea la solicitud y arma el paquete en segundo plano; `GET /exportaciones/{id}` devuelve el estado y, cuando está lista, un enlace firmado (HMAC, 10 minutos) que se descarga con `GET /exportaciones/{id}/archivo`. Plataforma pide su parte a `inventario-ventas` e `identidad-acceso` (`/internal/exportacion`, token de servicio con la operación `exportacion`), une los dos ZIP con un `LEEME.txt` y guarda el resultado. Máximo 5 solicitudes por día y una en curso por negocio; el archivo vence a los 7 días y un trabajo diario lo purga. Cada solicitud queda en el registro de acciones. Los CSV neutralizan textos que empiezan con `= + - @`.

**Fotos** (`PUT|GET|DELETE /api/v1/productos/{id}/foto`): solo JPEG, PNG o WebP reales (se verifican los bytes), máximo 2 MB.

Configuración nueva: `EXPORTACIONES_CLAVE_FIRMA` (mínimo 32 caracteres, obligatoria en plataforma), `EXPORTACIONES_DIRECTORIO` (plataforma) y `stockapp.fotos.directorio` (inventario). La ruta `/api/v1/exportaciones/**` se añadió al gateway.

Pendiente de este hito, dicho con claridad:

- **Almacén S3 (actualizado en el hito de infraestructura, ver al final)**: no hay credenciales ni SDK, así que exportaciones y fotos usan una carpeta local detrás de una interfaz (`AlmacenObjetos` en plataforma; `ServicioFotos` en inventario). Cambiar a S3 con enlaces prefirmados es escribir ese adaptador; hasta entonces no sirve con varias réplicas sin un volumen compartido.
- La exportación se arma en memoria y por servicio con un ZIP: vale para microempresas, pero un negocio muy grande necesitaría pasar a streaming.
- Las fotos no se reducen ni se recodifican, y los archivos huérfanos (si falla algo entre guardar el archivo y la base) no tienen aún un barrido.
- Siguen pendientes de hitos anteriores: BE-78 (aceptación del aviso por el dueño), evento `MovimientoRegistrado` y RabbitMQ (hoy se usa el puente HTTP).

## Hito 9: endurecimiento

**Observabilidad.** Cada servicio expone `/actuator/prometheus` y `/actuator/metrics` (latencia y errores por ruta, JVM, pool de conexiones) y, desde `kernel-datos`, tres métricas de la bandeja de salida: `stockapp_bandeja_pendientes`, `stockapp_bandeja_antiguedad_seconds` y `stockapp_bandeja_con_error`. La antigüedad creciente es la alerta principal: el bus o un destino están caídos. `/actuator/prometheus` no exige sesión porque solo es alcanzable por la red privada (el gateway no lo enruta); no abras ese puerto fuera de ella. Con el perfil `json` (`SPRING_PROFILES_ACTIVE=json`) los logs salen en JSON (formato ECS) con el `correlationId`.

**Pruebas de carga.** `CargaDeRendimientoIT` no corre en la compilación normal; se activa con:

```bash
STOCKAPP_TEST_DB_URL=jdbc:postgresql://localhost:5432/stockapp_test mvn -pl inventario-ventas -am verify -Dtest=CargaDeRendimientoIT -Dstockapp.carga=true -DargLine="-Dstockapp.carga=true" -Dstockapp.carga.segundos=60
```

Prepara 2.000 productos y 50.000 movimientos y lanza 8 hilos con una mezcla de ventas (40 %), búsquedas, stock, kárdex y panel. Medido en este entorno de desarrollo (una sola JVM, PostgreSQL local, sin el salto del gateway), 60 s, 50.914 peticiones, 0 errores y los saldos cuadran con el kárdex al final: ventas p95 18,7 ms; búsqueda p95 18,3 ms; stock p95 11,3 ms; kárdex p95 11,0 ms; panel p95 44,9 ms. El objetivo es 500 ms (RNF-02/03). Esto **no sustituye** la prueba con k6 contra preproducción (gateway, introspección de sesión, dos réplicas y red real), que sigue pendiente.

**Simulacro de restauración.** `ops/simulacro-restauracion.sh <base> [esquema]` respalda con `pg_dump`, restaura en una base descartable, compara las filas de todas las tablas y comprueba que cada saldo sea igual a la suma de sus movimientos. Probado sobre la base de pruebas (OK en 4 s). Cubre el respaldo lógico; la recuperación a un punto en el tiempo (WAL, RNF-07) depende de la base gestionada y se ensaya allí cada trimestre.

**Fallas inyectadas.** `FallasInyectadasIT` hace fallar la base a mitad de una venta, de una entrada y de la confirmación de una carga con Excel: no queda nada a medias, y reintentar con la misma operación funciona (la venta no se duplica). Antes ya había pruebas de bus caído (la bandeja acumula y reenvía), de inventario caído durante el alta de un negocio y de exportación con una parte caída.

**Revisión de seguridad** (manual, sobre el código nuevo y las superficies existentes):

- SQL: todo el SQL dinámico arma solo constantes o listas fijas (orden, filtros, nombres de tabla); los valores van siempre como parámetros.
- Excel: cabecera `PK` verificada, límites de tamaño y filas, DTD desactivado, límites de POI contra bombas zip (con prueba), tope de 30 archivos por hora y negocio.
- Fotos: tipo por bytes, 2 MB, clave generada por el servidor, `nosniff`.
- Exportación: solo dueño, enlace HMAC de 10 minutos, comparación en tiempo constante, tope diario, CSV con protección contra fórmulas.
- Rutas `/internal/**`: no están en el gateway y exigen token de servicio con la operación exacta (con pruebas por servicio).
- Los errores inesperados devuelven un mensaje genérico, sin detalles.
- Purgas (§9.4): exportaciones vencidas y cargas sin confirmar de más de 30 días.

Hallazgos que **no** se cambiaron: los valores por defecto de conexión a la base (`inventario_app`/`inventario_app`, etc.) son de desarrollo; en despliegue se deben pasar por variables y el rol debe tener otra clave. No se probó la recepción real de roles de base (DML sin DDL) con los servicios levantados.

Pendiente fuera de este hito, dicho con claridad: adaptador S3, RabbitMQ, BE-78, evento `MovimientoRegistrado`, prueba con k6 en preproducción, panel de control y alertas en CloudWatch, y los proyectos de la PWA y del panel de administración.

## Cierre de pendientes del backend

- **Eventos de la fase 2** (`inventario-ventas`): `MovimientoRegistrado` (uno por movimiento del kárdex), `VentaRegistrada` (con líneas) y `VentaAnulada`, dentro de la misma transacción que la operación (bandeja de salida). Nadie los consume aún y no tienen destino en el puente, así que solo se acumulan marcados como publicados cuando el relevo los procesa.
- **BE-78** (`plataforma`): `GET /api/v1/avisos/factura` y `POST /api/v1/avisos/factura/aceptar` (solo dueño). La aceptación es idempotente, por cuenta y versión del aviso, de solo inserción, y la primera vez queda en el registro de acciones. El aviso no bloquea la venta; la PWA decide cuándo mostrarlo.
- **Solicitud de baja** (BE-34, `plataforma`): `POST|GET|DELETE /api/v1/baja/solicitud` (solo dueño; una pendiente por negocio, avisa que conviene descargar los datos antes). Cuando el administrador da de baja el negocio, la solicitud pasa a «atendida».
- **Corrección de datos** (RF-58, BE-22 parcial): `POST /admin/api/v1/negocios/{id}/correccion` (administrador con reautenticación). Corrige RUC, razón social o tipo de contribuyente con las mismas validaciones y unicidad del alta; guarda en `tramite_soporte` (de solo inserción) qué verificó el administrador y el valor anterior, y lo registra en el registro del administrador.

Sigue pendiente, sin ocultarlo: aviso por correo a los dueños tras corregir el RUC, trámites de recuperación de acceso como flujo con verificación, vista previa al desactivar una tarifa de IVA, lista y cierre de las propias sesiones del administrador, correo al dueño al reemplazar una tarifa, crear categoría al asignarla a un producto, adaptador S3, RabbitMQ, prueba con k6 en preproducción y los proyectos de PWA y panel.

### Reemplazo de dueño (RF-57, RF-60)

- `GET /admin/api/v1/negocios/{id}/duenos` lista los dueños (plataforma se lo pide a identidad). `POST /admin/api/v1/negocios/{id}/reemplazo-dueno` (administrador con reautenticación) recibe el dueño a reemplazar, el nombre, correo y teléfono del nuevo, lo que verificó, el documento de traspaso y el motivo.
- Solo en negocios activos o suspendidos. En una **sociedad** es obligatorio indicar el documento que acredita el traspaso; en una persona natural se corrigen los datos del mismo titular (un traspaso a otra persona exige un negocio nuevo, regla del requisito).
- Identidad (`/internal/duenos/*`, token de servicio con la operación `duenos`) cambia nombre, correo y teléfono de la cuenta, le pone una contraseña temporal de 7 días, le exige aceptar de nuevo los términos, **cierra todas sus sesiones al instante**, avisa por correo a los demás dueños (plantilla nueva `dueno-reemplazado`) y al correo anterior (`correo-cambiado`). Un correo ya usado devuelve 409 sin cambiar nada.
- La contraseña temporal sale una sola vez en la respuesta al administrador (que debe darla por llamada al teléfono registrado). No queda en eventos, registros ni correos.
- Quedan: el trámite en `tramite_soporte` (de solo inserción: quién verificó qué, valores anteriores y nuevos, sin copias de documentos), el registro del administrador y la acción del negocio.
- Límite conocido: si identidad cambia la cuenta y justo después falla el guardado del trámite en plataforma, se registra el error en el log y se entrega igualmente la contraseña (identidad ya dejó su propio registro del administrador); no hay una transacción entre los dos servicios.

### Vista previa al desactivar una tarifa de IVA (AD-51)

`GET /admin/api/v1/tarifas-iva/{id}/impacto` (solo lectura) devuelve cuántos productos vivos y cuántos negocios usan la tarifa, con el mensaje para la confirmación. Plataforma se lo pregunta a inventario (`/internal/iva/impacto`, operación `iva-impacto`); si inventario no responde, devuelve 503 y no inventa un número. El listado y cierre de las propias sesiones del administrador (AD-05) ya existían en `/admin/api/v1/cuenta/sesiones` y salen de la lista de pendientes.

### Aviso por correo tras corregir los datos del negocio (RF-58)

Después de corregir RUC, razón social o tipo, plataforma pide a `auditoria-notificaciones` (evento `CorreoSolicitado`, plantilla `datos-negocio-corregidos`, ahora también en el puente de plataforma) un correo a cada dueño activo, con el RUC y la razón social nuevos. Es de mejor esfuerzo: si identidad no responde, la corrección sigue vigente y registrada, y solo se anota una advertencia en el log (no hay reintento del aviso). Crear una categoría al asignarla a un producto no necesita cambios del backend: la PWA llama a `POST /api/v1/categorias` y luego asigna el producto.

### Aviso a los dueños al reemplazar una tarifa de IVA

Antes de desactivar, plataforma le pide a inventario los negocios con productos vivos en esa tarifa (`/internal/iva/impacto` ahora devuelve también `negocioIds`, hasta 5.000) y, ya hecho el cambio, pide a identidad los dueños activos de cada uno y encola un correo (`tarifa-iva-reemplazada`). Es de mejor esfuerzo y secuencial: si inventario o identidad fallan, la tarifa igual se reemplaza y solo queda una advertencia en el log. Con muchos negocios convendrá pasarlo a una tarea en segundo plano con reintento.

### Recuperación de acceso por soporte (RF-47, RF-60)

`GET /admin/api/v1/negocios/{id}/miembros` lista las personas del negocio y `POST /admin/api/v1/negocios/{id}/recuperar-acceso` (administrador con reautenticación) asigna una contraseña temporal de 7 días a un empleado o dueño tras verificar su identidad; opcionalmente cambia su correo. Identidad (`/internal/miembros/*`, operación `duenos`) desbloquea la cuenta, cierra todas sus sesiones, avisa al correo anterior si cambió y, si es dueño, a los demás dueños (`acceso-recuperado-soporte`). Plataforma guarda el trámite (qué verificó el administrador, sin documentos ni la contraseña) y el registro del administrador. Misma limitación que el reemplazo de dueño: no hay transacción entre los dos servicios. Con esto BE-22 queda completo.

## Infraestructura (cierre)

- **S3**: `AlmacenObjetos`, `AlmacenLocal` y el nuevo `AlmacenS3` viven en `kernel-datos` (`almacen/`). Exportaciones (plataforma, prefijo `exportaciones/`) y fotos de productos (inventario) usan S3 cuando `STOCKAPP_ALMACEN_S3_BUCKET` está definido (`stockapp.almacen.s3.bucket`, `region`, `endpoint` y `access-key`/`secret-key` solo para MinIO; en AWS se usa el rol del servicio) y, si no, la carpeta local. Guarda con cifrado en reposo (AES-256 del lado del servidor) y rechaza claves que salgan del prefijo. **Probado solo con un cliente simulado** (`AlmacenS3Test`): no se corrió contra S3 ni MinIO reales, no hay Docker aquí; falta probarlo con `docker compose up minio` (crear antes el bucket) y definir una política de ciclo de vida (las exportaciones caducan a los 7 días en la aplicación, pero el objeto se borra con `purgar()`).
- **Alertas y tablero** (`ops/alertas-prometheus.yml`, `ops/grafana-tablero.json`): reglas para servicio caído, 5xx, latencia p95, bandeja de salida acumulada/atascada/con error, pool de conexiones y heap; tablero con peticiones, latencia, errores, bandeja y conexiones. Se comprobó que son YAML/JSON válidos; **no se cargaron en un Prometheus o Grafana reales**, y los umbrales son un punto de partida. Los nombres de las métricas `http_server_requests_*`, `hikaricp_*` y `jvm_*` son los estándar de Micrometer.
- **k6** (`ops/carga-k6.js`): escenario de ventas y consultas con los umbrales de los requisitos (ventas p95 < 300 ms, búsqueda p95 < 400 ms). La sintaxis se comprobó con Node, pero **k6 no se ejecutó** (no está instalado aquí) y las rutas se tomaron de los controladores y de la prueba de carga interna.
- **RabbitMQ**: sigue pendiente. Es el cambio más grande (publicador del relevo y consumidores en cuatro servicios) y sin un broker no habría forma de probarlo; hoy los eventos viajan por el puente HTTP con la misma lógica idempotente.

## Contratos OpenAPI

- **Dónde**: `contratos/openapi/`. Un documento por servicio y superficie: `identidad-negocio|admin`, `plataforma-negocio|admin`, `inventario-negocio`, `auditoria-negocio` (generados con springdoc a partir de los controladores) y `gateway-auth` (escrito a mano: ingreso, cierre de sesión, recuperación, `cuenta/yo` y reautenticación del panel, porque el gateway devuelve mapas sin tipo). Lo interno (`/internal/**`) nunca se publica.
- **Para clientes tipados**: cada operación tiene un `operationId` único (`controlador + método`, p. ej. `ventasRegistrar`), una etiqueta por controlador y, como respuesta `default`, el esquema `Problema` (RFC 9457 con `code` estable y `errors[]` por campo). La autenticación es la cookie de sesión del gateway (`credentials: 'include'`); los clientes nunca envían el token interno.
- **Prueba de contrato** (`ContratoOpenApiIT` en cada servicio): genera el documento (sin la URL del servidor, con claves ordenadas) y falla si difiere del versionado; se comprobó que falla al alterar un contrato. Si el cambio es intencional: `ops/generar-contratos.sh` y subir los JSON en el mismo commit. `GatewayIT` comprueba que las rutas de `gateway-auth.json` existen. springdoc está apagado por defecto (`springdoc.api-docs.enabled=false`) y solo se activa en esa prueba.
- **Límites**: el contrato refleja los tipos de los DTO (p. ej. `number` para decimales, sin formato de moneda) y los errores genéricos; no describe qué código de error devuelve cada operación ni los permisos requeridos (`@RequierePermiso`), eso sigue en los requerimientos. Una prueba que compare los esquemas de eventos entre servicios sigue pendiente.
