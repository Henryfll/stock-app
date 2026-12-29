# Requerimientos del backend: app de control de inventarios

23 de diciembre de 2026 · Actualizado el 24 de diciembre de 2026 · Henry Llamuca

Este documento deriva de [requerimientos-app-inventarios.md](requerimientos-app-inventarios.md), que sigue siendo la fuente de verdad del producto. Aquí se traduce lo definido a lo que debe construir el backend, que se diseña como **microservicios** sobre **Java y PostgreSQL**: servicios, comunicación, consistencia, modelo de datos, algoritmos críticos, seguridad, API y calidad. Los identificadores RF, RNF, reglas y decisiones (por ejemplo «regla 17» o «decisión 8») remiten al documento general; si allí se renumera, este se actualiza.

Los otros dos documentos de la serie (PWA y panel de administración) consumirán el contrato de API que se define aquí.

## 1. Alcance del backend

El backend es un conjunto de servicios Java con un servidor PostgreSQL que:

- Atiende **dos superficies de API** con autenticación y dominio separados: la de negocios (PWA de dueños y empleados) y la de la plataforma (panel del administrador).
- Es la **única autoridad** de reglas de negocio, permisos y cálculos (RNF-12). Los clientes solo presentan y capturan.
- Lleva el kárdex como fuente de verdad del stock, el costo y la utilidad (reglas 1 a 28).
- Garantiza el aislamiento entre negocios en la capa de datos (decisión 13 ajustada, RNF-06).

Fuera del backend del MVP (ver sección 14): facturación electrónica, planes de pago, caja, compras, reportes avanzados y alertas por correo.

## 2. Stack tecnológico

| Capa | Elección | Motivo |
| --- | --- | --- |
| Lenguaje | Java 25 LTS (decisión tomada; se fija la versión de parche estable al crear el proyecto) | Hilos virtuales, `record`, `sealed`, patrones; soporte a largo plazo |
| Framework | Spring Boot 4.x, última versión estable al crear el proyecto (decisión tomada), con Spring Cloud solo donde aporte | Estándar de la industria; cada servicio es una aplicación Spring Boot |
| Gateway | Spring Cloud Gateway | Entrada única, autenticación, enrutamiento y límites de tasa |
| Modularidad interna | Spring Modulith dentro de `inventario-ventas` | Ese servicio es grueso; sus módulos se verifican en las pruebas |
| Base de datos | PostgreSQL 17 (mínimo 16): un servidor, un esquema por servicio | `NUMERIC` exacto, transacciones robustas, `timestamptz`, restricciones de integridad |
| Acceso a datos | Spring Data JPA (Hibernate) para el CRUD; `JdbcClient` con SQL explícito para el kárdex y los reportes | Las rutas críticas (descuento atómico, saldos, cortes) se controlan con SQL |
| Migraciones | Flyway, una historia por esquema, scripts SQL versionados | Los roles, las restricciones y los disparadores se versionan como SQL |
| Mensajería | RabbitMQ administrado (Amazon MQ), con colas duraderas, confirmaciones del editor y colas de mensajes fallidos | Eventos asíncronos entre servicios; más simple de operar que Kafka |
| Eventos confiables | Patrón de bandeja de salida transaccional en PostgreSQL | Un evento se publica si y solo si la transacción que lo originó se confirmó |
| Resiliencia | Resilience4j (tiempos límite, reintentos, cortacircuitos, límites de concurrencia) | Una caída parcial no debe tumbar todo |
| Seguridad | Spring Security 6; Argon2id para contraseñas; TOTP para el administrador; JWT interno firmado | Ver sección 7 |
| Validación | Jakarta Validation más validadores propios (RUC, cédula) | Mensajes en español |
| API | REST con JSON, OpenAPI 3 generado con springdoc, un contrato por servicio | Alimenta los clientes de la PWA y del panel |
| Excel | Apache POI con lectura en streaming para `.xlsx` | Estándar para leer y escribir Excel desde Java |
| Correo | Amazon SES, con Spring Mail por SMTP o su API; dominio verificado con SPF, DKIM y DMARC | Enlaces de recuperación y avisos |
| Fotos y archivos | Amazon S3 con bucket privado, cifrado en reposo, URL prefirmadas y fotos servidas por una CDN (CloudFront) | La base no guarda binarios |
| Tareas programadas | `@Scheduled` con ShedLock sobre PostgreSQL | Evita que dos réplicas ejecuten la misma tarea |
| Observabilidad | Actuator, Micrometer, logs JSON y OpenTelemetry con trazas distribuidas | Seguir una petición a través de varios servicios; 99,5 % (RNF-08) |
| Compilación | Maven multimódulo en un solo repositorio, con Java toolchain fijo | Reproducible; compartir el kernel y los contratos sin publicar artefactos |
| Pruebas | JUnit 5, AssertJ, Testcontainers (PostgreSQL y RabbitMQ reales), ArchUnit, REST Assured y pruebas de contrato (Spring Cloud Contract o Pact) | Las pruebas de aislamiento, concurrencia y eventos exigen infraestructura real |
| Empaquetado | Una imagen de contenedor por servicio; configuración por variables de entorno (12-factor) | Despliegue en cualquier nube |

**Convenciones.** Nombres de dominio en español sin tildes (`Venta`, `Producto`, `Kardex`, tablas `venta`, `movimiento_kardex`); los sufijos técnicos y los términos de framework en inglés. El `groupId` y el paquete raíz (propuesta: `ec.stockapp`) se fijan al crear el proyecto.

## 3. Arquitectura

### 3.1 Servicios

Se parte el sistema por contexto de negocio, con servicios gruesos. La regla que guía el corte es que **lo que debe ser atómico vive en el mismo servicio**: el kárdex, el descuento de stock, la venta, los locales y los clientes comparten transacción, de modo que no hacen falta sagas en la ruta de venta.

| Servicio | Abrev. | Responsabilidad | RF principales |
| --- | --- | --- | --- |
| `gateway` | GW | Entrada única: valida la sesión, mina el token interno, enruta, limita la tasa y aplica CORS y CSRF | RNF-12 |
| `identidad-acceso` | IA | Cuentas, contraseñas, sesiones, bloqueo, recuperación, términos, 2FA del administrador, roles, catálogo de permisos, membresías, equipo, registro de ingresos, recorrido guiado | RF-03 a 12, 42, 46, 47, 49 a 54, 59 |
| `plataforma` | PL | Registro de negocios (RUC y ficha), estado y plan, alta y ciclo de vida, catálogos globales (tarifas de IVA, formas de pago, tipos de negocio, contacto de soporte), soporte, trámites, registro del administrador, solicitud de baja y exportación | RF-37 a 41 (ficha), 45, 48, 55 a 62 |
| `inventario-ventas` | IV | Catálogo, locales, kárdex y saldos, costo promedio, lotes, entradas, bajas, transferencias, conteos, ventas, devoluciones, anulaciones, clientes, panel y carga con Excel | RF-01, 02, 13 a 36 |
| `auditoria-notificaciones` | AN | Registro inalterable de acciones y del administrador, y envío de correos a partir de eventos | RF-43, 59 |

Cada servicio es un proyecto Spring Boot independiente, con su esquema, su rol de base de datos y su despliegue, y puede tener varias réplicas porque no guarda estado en memoria.

**Por qué no más servicios.** Separar catálogo, inventario y ventas obligaría a coordinar con sagas cada venta (descontar stock en un servicio y registrar la venta en otro) y a compensar errores a mano, lo que añade latencia y puntos de falla justo en la ruta más crítica. Un equipo pequeño no lo necesita. Si más adelante un servicio crece, se extrae un módulo de `inventario-ventas` (los límites de Spring Modulith ya lo preparan).

### 3.2 Diagrama

```mermaid
flowchart LR
  PWA["PWA de dueños y empleados"] --> GWN["gateway (negocios)"]
  PAN["Panel del administrador"] --> GWA["gateway (plataforma)"]
  GWN --> IA["identidad-acceso"]
  GWA --> IA
  GWN --> PL["plataforma"]
  GWN --> IV["inventario-ventas"]
  GWN --> AN["auditoria-notificaciones"]
  GWA --> PL
  PL -. REST interno .-> IA
  PL -. REST interno .-> IV
  IV -. eventos .-> MQ[("RabbitMQ")]
  IA -. eventos .-> MQ
  PL -. eventos .-> MQ
  MQ --> AN
  MQ --> IV
  MQ --> IA
  IA --- DB1[("esquema identidad")]
  PL --- DB2[("esquema plataforma")]
  IV --- DB3[("esquema inventario")]
  AN --- DB4[("esquema auditoria")]
```

Los cuatro esquemas viven en un mismo servidor PostgreSQL. El gateway se despliega con dos perfiles, `negocios` y `plataforma`, con dominios, cookies y rutas distintos.

### 3.3 Camino de una petición

1. El cliente envía la petición con su cookie de sesión al gateway de su superficie.
2. El gateway extrae el token y consulta a `identidad-acceso` (`POST /internal/sesiones/introspeccion`), que valida la sesión en la base, comprueba el estado de la cuenta y del negocio, y devuelve el contexto actual: cuenta, negocio, rol, **permisos efectivos**, locales asignados y estado del negocio. No hay caché en el MVP, de modo que la revocación y el cambio de rol rigen desde la siguiente petición (RF-09, 10 y 06).
3. El gateway rechaza lo que no corresponda (sesión vencida, negocio suspendido o dado de baja con sus datos de contacto, cambio de contraseña pendiente) y, si todo es válido, **firma un token interno** de vida corta (30 a 60 segundos) con ese contexto y lo envía al servicio destino.
4. El servicio destino verifica la firma con la clave pública del gateway, lee los permisos del token, aplica `@RequierePermiso`, valida el alcance de local y toma el `negocio_id` del token para filtrar todo acceso a datos (sección 7.3).

Los servicios **nunca confían en un encabezado sin firma** y no son accesibles desde fuera sino por el gateway. Las rutas `/internal/**` solo aceptan tokens de servicio (sección 7.4).

### 3.4 Comunicación entre servicios

| Tipo | Cuándo | Reglas |
| --- | --- | --- |
| REST síncrono interno | Cuando se necesita la respuesta ahora: introspección de sesión, pasos del alta de un negocio, validar locales | Tiempo límite corto, reintentos solo en operaciones idempotentes, cortacircuitos; nunca en la ruta de una venta |
| Eventos asíncronos | Para avisar de algo que ya ocurrió: auditoría, correos, copias de lectura, cambios de catálogos globales | Publicados desde una bandeja de salida; entrega al menos una vez; consumidores idempotentes |

**Bandeja de salida.** Cada servicio escribe sus eventos en la tabla `evento_salida` de su esquema dentro de la misma transacción que el cambio de datos. Un proceso de reenvío los lee con `FOR UPDATE SKIP LOCKED`, los publica en RabbitMQ con confirmación y los marca como enviados. Así no se pierde un evento ni se publica uno de una transacción revertida.

**Consumidores.** Cada consumidor guarda los identificadores de los eventos que ya procesó (`evento_procesado`) y los ignora si llegan otra vez. Los eventos que cambian el estado de un objeto llevan un número de versión por objeto, y el consumidor descarta los que llegan desordenados con una versión menor. Los mensajes que fallan varias veces van a una cola de mensajes fallidos con alerta.

**Sobre de los eventos.** `id`, `tipo`, `version_esquema`, `negocio_id`, `ocurrido_en`, `version_objeto` y `datos`. El contrato de cada evento se versiona en el módulo `contratos` y las pruebas de contrato lo comprueban.

| Evento | Productor | Consumidores | Efecto |
| --- | --- | --- | --- |
| `NegocioEstadoCambiado` | PL | IA, IV | Copia local del estado (activo, suspendido, dado de baja) |
| `TarifaIvaCambiada`, `FormaPagoCambiada`, `TipoNegocioCambiado` | PL | IV | Copias de lectura de los catálogos globales |
| `TarifaIvaReemplazada` | PL | IV | Reasigna los productos a la tarifa indicada y avisa a los dueños (regla 23) |
| `LocalCreado`, `LocalActualizado`, `LocalDesactivado` | IV | IA | Copia de locales para validar asignaciones de empleados |
| `AccionRegistrada` | IA, PL, IV | AN | Registro de acciones sensibles (RF-43) |
| `AccionAdminRegistrada` | PL, IA | AN | Registro inalterable del administrador (RF-59) |
| `CorreoSolicitado` | IA, PL, IV | AN | Envío del correo con reintentos |
| `NegocioDadoDeBaja` | PL | IA, IV | Cierra las sesiones y bloquea las escrituras |

### 3.5 Datos entre servicios

- **Un esquema por servicio.** Cada servicio es dueño de su esquema y de su rol de base; ningún servicio tiene permisos sobre el esquema de otro (decisión 13 ajustada).
- **Sin llaves foráneas entre esquemas.** Los servicios se refieren entre sí por `negocio_id`, `local_id`, `cuenta_id` y similares. La integridad entre servicios se garantiza por proceso (validación al escribir y copias de lectura), no por la base.
- **Copias de lectura.** Un servicio que necesita datos ajenos guarda una copia mínima alimentada por eventos y, si no la encuentra, la pide por REST interno una vez (ver tabla de eventos). Las copias son de solo lectura para el servicio que las guarda.
- **Identificadores.** Números secuenciales por esquema (decisión 15); `negocio_id` es el mismo en todos los servicios.
- **Respaldo.** Un único respaldo de todo el servidor (decisión 16), con recuperación a un punto en el tiempo. Restaurar un solo servicio equivale a restaurar su esquema.

### 3.6 Patrones de consistencia que exige la separación

**Alta de un negocio (plataforma orquesta).** Es la única saga del MVP: la dispara el administrador, no está en una ruta crítica y se puede reintentar. Cada paso lleva un `alta_id` UUID como clave de idempotencia.

| Paso | Servicio | Acción | Si falla |
| --- | --- | --- | --- |
| 1 | PL | Valida el RUC y el correo del dueño con IA (consulta de disponibilidad); crea el negocio en estado `alta_pendiente`, con el RUC reservado | El alta se rechaza sin efectos |
| 2 | IA | Crea la cuenta del dueño, los roles Dueño y Vendedor y la membresía | Reintento; si el correo se ocupó mientras tanto, el negocio pasa a `alta_fallida` y libera el RUC |
| 3 | IV | Crea el primer local y las categorías sugeridas del tipo de negocio (RF-41) | Reintento; el negocio sigue `alta_pendiente` |
| 4 | PL | Marca el negocio como activo y publica `NegocioEstadoCambiado` | Reintento |

El administrador ve el estado de cada alta en el panel y puede reintentar los pasos pendientes. Un negocio `alta_fallida` nunca llegó a existir: su RUC queda libre y se puede volver a usar (decisión confirmada; la regla de no reutilizar aplica a los negocios que llegaron a estar activos).

**Estado de un negocio (RF-48, RF-62).** Cuando el administrador suspende o da de baja un negocio, PL cambia el estado, espera la confirmación de IA por REST interno (para que las sesiones se rechacen desde ese instante) y publica el evento para las demás copias. IV rechaza las escrituras de un negocio que no esté activo aunque la petición pase por otro camino.

**Cierre de un local (regla 16).** Es una operación de IV: comprueba que el stock sea cero y desactiva el local en la misma transacción. IA recibe `LocalDesactivado` y deja de incluirlo en los locales efectivos de los empleados.

**Cambios de tarifa de IVA (regla 23).** PL guarda el cambio y publica el evento; IV reasigna sus productos y avisa a los dueños. Hay una ventana de segundos en que los productos aún tienen la tarifa anterior; las ventas de esa ventana usan la tarifa que rige a la fecha, que IV ya conoce por su copia de tarifas.

**Descarga de información (RF-45).** PL orquesta: pide a IA e IV que generen su parte en archivos del almacenamiento de objetos y entrega al dueño un solo paquete con enlace de corta vigencia.

### 3.7 Qué pasa cuando algo falla

| Si falla… | Efecto | Mitigación |
| --- | --- | --- |
| `identidad-acceso` | Nadie inicia sesión ni opera, porque toda petición se introspecciona | Dos réplicas como mínimo, consulta indexada, tiempo límite corto |
| `inventario-ventas` | No se vende ni se mueve stock | Dos réplicas, despliegues graduales, pruebas de carga |
| `plataforma` | Se detiene el panel del administrador y las altas; los negocios siguen vendiendo con las copias locales de catálogos y de estado | Cola de eventos acumulada; reintentos del alta |
| `auditoria-notificaciones` | Las operaciones siguen; los correos y los registros se retrasan | La bandeja de salida y RabbitMQ conservan los eventos |
| RabbitMQ | Las operaciones siguen; los eventos se acumulan en la bandeja de salida | Alerta por antigüedad de la bandeja |
| PostgreSQL | Todo se detiene | Réplica y recuperación a un punto en el tiempo (RNF-07) |

## 4. Requerimientos funcionales del backend

Cada fila resume lo que el backend debe exponer y garantizar. La columna «Serv.» indica el servicio responsable (sección 3.1). Los criterios de aceptación detallados siguen en el documento general. «Endpoints» son propuestas de recurso, no el contrato final.

### 4.1 Identidad y sesiones

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-01 | IA | Iniciar sesión con correo y contraseña y emitir una sesión | RF-46; devuelve el estado de términos y de contraseña temporal |
| BE-02 | IA, GW | Forzar el cambio de contraseña temporal y la aceptación de términos antes de cualquier otra operación | RF-46, 49; el gateway solo deja pasar esos dos endpoints; se guarda la fecha y la versión de los términos |
| BE-03 | IA | Validar contraseñas: 8 caracteres como mínimo y no estar entre las más comunes | RF-49; lista de contraseñas comunes empaquetada; la temporal caduca a los 7 días sin usarse |
| BE-04 | IA | Bloquear la cuenta 15 minutos tras 5 intentos fallidos y avisar por correo a los dueños | RF-51; el contador vive en la base, no en memoria; el aviso sale como evento |
| BE-05 | IA | Gestionar sesiones: listar dispositivos, cerrar una o todas, caducar a los 30 días sin uso | RF-10, 52; la revocación aplica en la siguiente petición |
| BE-06 | IA | Cambiar la propia contraseña, cerrando las demás sesiones | RF-50 |
| BE-07 | IA | Recuperar el acceso con un enlace de un solo uso y 1 hora de vigencia | RF-54; solo se guarda el hash del token; el correo sale como evento |
| BE-08 | IA | Registrar cada ingreso (fecha, dispositivo, resultado) y exponerlo al dueño | RF-53; el registro vive en IA, de solo inserción |

### 4.2 Equipo, roles y permisos

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-10 | IA | Crear empleados con contraseña temporal, rol y locales; el correo es único en la plataforma | RF-03; los locales se validan contra la copia de locales de IA |
| BE-11 | IA | Cambiar locales, rol o estado de un empleado; los cambios rigen desde la siguiente petición | RF-04, 06, 09; cada cambio emite `AccionRegistrada` |
| BE-12 | IA | Gestionar roles a partir del catálogo de permisos; el rol Dueño no se edita ni se desactiva; los permisos reservados no se asignan a otros roles | RF-05 |
| BE-13 | IA | Nombrar y quitar dueños garantizando al menos uno por negocio y avisando a los demás | RF-07; se protege con una restricción transaccional, no solo en código |
| BE-14 | IA | Restablecer contraseña y cambiar el correo de un empleado con aviso al correo anterior | RF-11, 12 |
| BE-15 | GW, IA | Resolver en cada petición el negocio, los permisos efectivos y los locales, y rechazar lo que no corresponda | RF-13, RNF-12; el catálogo de permisos vive en el código y se siembra en la base |
| BE-16 | GW, IA | Rechazar toda petición de un negocio suspendido o dado de baja con un error específico que lleve los datos de contacto | RF-48; el gateway lo decide con la introspección |

### 4.3 Plataforma (administrador)

La lista de recursos que el panel necesita del contrato `/admin/api/v1` está en la sección 10 del documento del panel y forma parte de este alcance.

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-20 | PL, IA, IV | Dar de alta un negocio, su primer local y su primer dueño mediante la saga de la sección 3.6 | RF-55; valida el RUC (sección 8.1) y la unicidad del RUC y del correo; precarga categorías (RF-41) |
| BE-21 | PL | Buscar negocios por nombre, dueño o estado; suspender, reactivar y dar de baja | RF-56, 62; la baja nunca borra datos |
| BE-22 | PL, IA | Reemplazar dueño, corregir RUC, razón social o tipo de contribuyente, y atender recuperación como trámite con verificación | RF-57, 58, 60; cada trámite guarda quién verificó qué y cuándo, sin copia de documentos |
| BE-23 | PL | Administrar catálogos globales: formas de pago, tipos de negocio, tarifas de IVA y datos de contacto de soporte | RF-38, 40, 61, 48; cada cambio se publica como evento |
| BE-25 | IA, PL | Proteger a los administradores con contraseña más TOTP y permitir que uno restablezca al otro | RF-59; los administradores se crean por script, sin pantalla de registro |
| BE-26 | PL, AN | Mantener un registro del administrador que no se pueda editar ni borrar | RF-59; ver sección 7.5 |

### 4.4 Negocio y locales

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-30 | IV | Crear, editar y desactivar locales; desactivar solo con stock cero | RF-01, regla 16; publica los eventos de locales |
| BE-31 | PL | Completar y editar la ficha del negocio, con el RUC, la razón social y el tipo de contribuyente solo de lectura para el dueño | RF-39; el dueño usa la superficie de negocios, el administrador la de plataforma |
| BE-32 | PL | Cambiar el tipo de negocio sin modificar productos existentes | RF-40 |
| BE-33 | IA | Guardar si el usuario ya vio o saltó el recorrido guiado | RF-42; es un dato por cuenta, no genera movimientos |
| BE-34 | PL, IA, IV | Descargar toda la información del negocio y registrar la solicitud de baja | RF-45; ver sección 9.3 |

### 4.5 Catálogo

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-40 | IV | CRUD de productos con eliminación lógica solo con stock cero en todos los locales | RF-14, regla 7; el campo costo es solo costo inicial y sugerido |
| BE-41 | IV | Ocultar el costo a quien no tenga el permiso de ver costos y utilidad, también en las respuestas de la API | RF-14, 27, 34; se filtra en el servidor con los permisos del token |
| BE-42 | IV | CRUD de categorías de un nivel, unidades del catálogo y propias, y presentaciones con equivalencia | RF-15, 16, 17 |
| BE-43 | IV | Asignar códigos de barras: uno principal y adicionales, únicos en el negocio y no reutilizables; generar el código interno `P000123` | RF-18, regla 25 |
| BE-44 | IV | Buscar por nombre o código con respuesta en menos de 1 segundo con 2.000 ítems | RF-22; índice por código exacto y búsqueda de texto con `pg_trgm` |
| BE-45 | IV | Resolver un código a su ítem (producto o presentación) y su cantidad base | RF-23 |
| BE-46 | IV | Duplicar un producto sin stock, kárdex ni códigos | RF-19 |
| BE-47 | IV | Calcular el precio final con la tarifa de IVA vigente y devolverlo junto al precio sin IVA | RF-14, regla 12; usa la copia local de tarifas |

### 4.6 Carga inicial con Excel

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-50 | IV | Generar y servir la plantilla de Excel | RF-20 |
| BE-51 | IV | Validar el archivo sin guardar y devolver los errores por fila | RF-20; se guarda un registro de carga con el resultado |
| BE-52 | IV | Confirmar la carga de forma idempotente | RF-20, regla 11; la clave del producto es su código principal; el stock inicial se carga una sola vez por producto, local y lote y las filas repetidas se marcan «ya cargado» |
| BE-53 | IV | Crear las categorías que no existan y avisarlo en el resultado | RF-20 |

### 4.7 Inventario

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-60 | IV | Registrar entradas con local, cantidad (base o presentación), costo, lote y caducidad | RF-24; sin permiso de costos se guarda sin costo; lote automático si el producto lo usa y no se digita |
| BE-61 | IV | Completar el costo faltante de una entrada con un ajuste de costo hacia adelante, sobre las unidades de esa entrada que siguen en stock | RF-25, regla 15; fórmula en la sección 6.3; una entrada se completa una sola vez |
| BE-62 | IV | Registrar bajas con motivo obligatorio | RF-26 |
| BE-63 | IV | Transferir entre locales de forma atómica y conservando el lote | RF-02, reglas 10 y 19 |
| BE-64 | IV | Consultar el kárdex por producto, local y lote, con paginación y filtro de entradas sin costo | RF-27, RF-25 |
| BE-65 | IV | Definir stock mínimo por local y listar lo que hay que reponer | RF-28 |
| BE-66 | IV | Hacer conteos con hora de corte, comparar con el kárdex a esa hora y ajustar tras la aprobación | RF-29, regla 5; ver sección 6.5 |
| BE-67 | IV | Controlar lotes y caducidad por producto, y listar lo vencido y lo próximo a vencer | RF-30, reglas 17 a 21; el plazo de aviso es configurable |
| BE-68 | IV | Mantener el costo promedio del producto, único para el negocio | regla 2, decisión 4; ver sección 6.3 |
| BE-69 | IV | Revisar cada noche que los saldos coincidan con la suma del kárdex | decisión 1; ver sección 9.2 |

### 4.8 Ventas y clientes

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-70 | IV | Registrar una venta con varias líneas, descuento por línea, presentación, lote, cliente opcional y una forma de pago | RF-31; stock insuficiente devuelve un error de negocio y no guarda nada |
| BE-71 | IV | Calcular el IVA por línea sobre el valor descontado, redondeado al centavo, y guardar la tarifa aplicada | regla 12 |
| BE-72 | IV | Congelar en cada línea el precio y el costo del momento y calcular la utilidad | regla 3; sin costo, la utilidad es «no disponible» y no se suma (regla 15) |
| BE-73 | IV | Avisar cuando el precio queda bajo el costo, sin bloquear | regla 6; el servidor devuelve la advertencia y el cliente confirma |
| BE-74 | IV | Registrar devoluciones de cliente (con o sin regreso al stock) y a proveedor | RF-32, reglas 14 y 26 |
| BE-75 | IV | Anular una venta con un documento vinculado y movimientos inversos | RF-33; la venta original no se modifica |
| BE-76 | IV | Listar y detallar ventas según el permiso de ver todas o solo las propias | RF-35 |
| BE-77 | IV | Entregar los totales del panel por local y fecha, coherentes con los movimientos | RF-34 |
| BE-78 | PL | Mostrar el aviso de que el registro no reemplaza la factura y guardar la aceptación del dueño | RF-37 |
| BE-79 | IV | CRUD de clientes por negocio, con identificación única dentro del negocio, historial de ventas y desactivación en lugar de borrado | RF-36 |

### 4.9 Impuestos y auditoría

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-81 | PL, IV | Resolver la tarifa de IVA vigente a una fecha y, al desactivar una tarifa, reasignar los productos a la que indicó el administrador | RF-38, regla 23; PL publica `TarifaIvaReemplazada` e IV reasigna |
| BE-82 | AN | Registrar las acciones sensibles con usuario, local, fecha y valores anterior y nuevo, y consultarlas con filtros | RF-43; se alimenta de `AccionRegistrada` |
| BE-83 | todos | Garantizar la idempotencia de cada documento por su identificador de operación | RF-44, decisión 8; ver sección 6.1 |

### 4.10 Plataforma técnica

| ID | Serv. | Requerimiento | Notas |
| --- | --- | --- | --- |
| BE-90 | GW | Enrutar, autenticar con introspección, minar el token interno y aplicar límites de tasa, CORS y CSRF, con un perfil por superficie | sección 3.3 |
| BE-91 | todos | Verificar la firma del token interno, aplicar permisos y alcance de local, y filtrar todo acceso a datos por el `negocio_id` del token | sección 7.2 y 7.3 |
| BE-92 | todos | Publicar eventos con bandeja de salida y consumirlos de forma idempotente | sección 3.4 |
| BE-93 | AN | Enviar correos con reintentos y retroceso exponencial, sin incluir nunca contraseñas temporales | RF-60; sección 9.1 |
| BE-94 | todos | Autenticar las llamadas entre servicios con tokens de servicio de corta vida y audiencia restringida | sección 7.4 |
| BE-96 | GW | Recibir errores del cliente (PWA y panel) en un endpoint propio, con límite de tamaño y de tasa, descartar campos con datos personales y registrarlos con el identificador de correlación | RNF-09; los errores quedan en CloudWatch, sin servicios externos; ver FE-95 |
| BE-97 | GW | Comparar el encabezado `X-App-Version` de cada petición con la versión mínima soportada y responder `426` con el código `CLIENTE_DESACTUALIZADO` cuando el cliente sea más viejo | La PWA y el panel obligan a recargar; la versión mínima es configuración, no código |
| BE-95 | todos | Propagar un identificador de correlación y trazas distribuidas en cada petición y evento | sección 11 |

## 5. Modelo de datos

### 5.1 Convenciones

- Claves primarias `BIGINT GENERATED ALWAYS AS IDENTITY` por esquema (decisión 15). Además, cada venta lleva un **número consecutivo por negocio** (columna `numero`, único por `(negocio_id, numero)`) tomado de la tabla `contador_negocio` con `UPDATE contador_negocio SET ultimo = ultimo + 1 WHERE negocio_id = :id AND tipo = 'VENTA' RETURNING ultimo` dentro de la misma transacción de la venta, tomándolo al final de la transacción para que el bloqueo dure lo mínimo; si la transacción se revierte, el número no se consume y no quedan saltos; las ventas anuladas conservan su número. El `operacion_id` (UUID) es una columna distinta y nunca la clave.
- Fechas y horas en `timestamptz` guardadas en UTC con la hora de la base (`now()`), no la del cliente (regla 27). Fechas sin hora (caducidad, vigencia de tarifas) en `date`.
- Dinero y cantidades en `NUMERIC(14,2)` (regla 28). En Java, `BigDecimal` con `RoundingMode.HALF_UP` y objetos de valor `Dinero` y `Cantidad`; nunca `double`.
- Toda tabla de negocio lleva `negocio_id NOT NULL` con índice que lo incluye como primer campo, y llaves foráneas compuestas `(negocio_id, id)` dentro del mismo esquema, para que una fila no apunte a otro negocio.
- Inactivar en lugar de borrar: columna `estado` o `activo`; sin `DELETE` en las tablas de dominio (regla 7).
- Columnas de auditoría técnica: `creado_en`, `creado_por`, `actualizado_en` y `version` (bloqueo optimista) en las tablas de CRUD.
- Sin llaves foráneas entre esquemas (sección 3.5).

### 5.2 Entidades principales por servicio

```mermaid
erDiagram
  CUENTA ||--o{ MEMBRESIA : participa
  ROL ||--o{ MEMBRESIA : define
  ROL ||--o{ ROL_PERMISO : incluye
  MEMBRESIA ||--o{ MEMBRESIA_LOCAL : asignada
  CUENTA ||--o{ SESION : abre
  PRODUCTO ||--o{ PRESENTACION : tiene
  PRODUCTO ||--o{ CODIGO_BARRAS : identifica
  PRODUCTO ||--|| PRODUCTO_COSTO : promedia
  PRODUCTO ||--o{ LOTE : separa
  LOTE ||--o{ SALDO : acumula
  LOCAL ||--o{ SALDO : guarda
  DOCUMENTO ||--o{ DOCUMENTO_LINEA : contiene
  DOCUMENTO_LINEA ||--o{ MOVIMIENTO_KARDEX : genera
  LOTE ||--o{ MOVIMIENTO_KARDEX : afecta
  DOCUMENTO ||--o| VENTA : detalla
  CLIENTE ||--o{ VENTA : compra
```

| Servicio y esquema | Tablas propias | Copias de lectura (alimentadas por eventos) |
| --- | --- | --- |
| `identidad-acceso` (`identidad`) | `cuenta`, `sesion`, `intento_ingreso`, `token_recuperacion`, `aceptacion_terminos`, `membresia`, `membresia_local`, `rol`, `rol_permiso`, `permiso`, `preferencia_cuenta` | `negocio_estado_ref`, `local_ref` |
| `plataforma` (`plataforma`) | `negocio`, `solicitud_baja`, `alta_negocio` (saga), `tarifa_iva`, `forma_pago`, `tipo_negocio`, `tipo_negocio_categoria`, `parametro_plataforma`, `tramite_soporte`, `aceptacion_aviso`, `registro_admin_local` | — |
| `inventario-ventas` (`inventario`) | `local`, `producto`, `categoria`, `unidad`, `presentacion`, `codigo_barras`, `secuencia_codigo`, `lote`, `saldo`, `producto_costo`, `documento`, `documento_linea`, `movimiento_kardex`, `conteo`, `conteo_linea`, `venta`, `venta_linea`, `venta_anulacion`, `contador_negocio`, `devolucion`, `devolucion_linea`, `cliente`, `carga_excel` | `tarifa_iva_ref`, `forma_pago_ref`, `tipo_negocio_ref`, `negocio_estado_ref` |
| `auditoria-notificaciones` (`auditoria`) | `registro_accion`, `registro_admin`, `correo_pendiente` | — |
| Todos | `evento_salida`, `evento_procesado`, `shedlock` | — |

Notas: `negocio.ruc` tiene índice único global, salvo los negocios `alta_fallida` (sección 3.6); `codigo_barras` tiene índice único `(negocio_id, codigo)` que incluye ítems eliminados; `cuenta.correo` es único en minúsculas en toda la plataforma; `movimiento_kardex`, `documento`, `registro_accion` y `registro_admin` son de solo inserción (sección 6.2).

### 5.3 Restricciones que la base debe hacer cumplir

Lo siguiente no depende de que el código sea correcto:

- Saldo nunca negativo: `CHECK (cantidad >= 0)` en `saldo`.
- RUC único y correo único: índices únicos sobre `negocio.ruc` y `lower(cuenta.correo)`.
- Un solo documento por operación: índice único `(negocio_id, operacion_id)` en `documento`.
- Un dueño mínimo: se valida dentro de la transacción que cambia roles, bloqueando las filas de membresía del negocio.
- Códigos de barras únicos por negocio, y stock inicial único por producto, local y lote.
- Integridad entre negocios dentro de un esquema con llaves foráneas compuestas `(negocio_id, id)` (sección 5.1). El aislamiento de lectura lo garantiza el código (sección 7.3).

## 6. Kárdex, stock y costos (en `inventario-ventas`)

Esta es la parte de mayor riesgo del sistema. Se escribe con SQL explícito, se prueba con concurrencia real y se revisa con especial cuidado. Todo lo siguiente ocurre en una **sola transacción local**: venta, descuento de stock, movimientos, costo y evento de auditoría.

### 6.1 Idempotencia (decisión 8, RF-44)

Todo documento que cambia stock o dinero (venta, entrada, baja, transferencia, conteo, devolución, anulación) recibe un `operacion_id` UUID generado en el dispositivo.

1. La primera sentencia de la transacción inserta el documento con `ON CONFLICT (negocio_id, operacion_id) DO NOTHING`.
2. Si el insert no devuelve fila, otra petición ya lo creó (o lo está creando): se espera su resultado y se devuelve el documento original con el mismo código HTTP, sin repetir efectos.
3. Si dos reintentos llegan a la vez, el índice único obliga a esperar al primero, y el segundo recibe el resultado ya confirmado.

El gateway no reintenta peticiones que cambian datos; el reintento lo decide el cliente con el mismo `operacion_id`.

### 6.2 Inalterabilidad (regla 1, decisión 6)

- El rol de la aplicación solo tiene `INSERT` y `SELECT` sobre `documento`, `documento_linea` y `movimiento_kardex`, y ningún `UPDATE` ni `DELETE`.
- Un disparador adicional rechaza cualquier `UPDATE` o `DELETE` sobre esas tablas, incluso del propietario.
- Un error se corrige con un movimiento nuevo cuyo campo `revierte_id` apunta al movimiento original.
- Los estados que cambian (por ejemplo «anulada») viven en tablas separadas (`venta_anulacion`) y no en el documento.

### 6.3 Costo promedio (regla 2, regla 15, regla 26, decisión 4)

`producto_costo` guarda, por producto: `cantidad_total` (stock de todos los locales), `costo_promedio` (nulo si «no disponible») y `valor_acumulado`. Todos son `NUMERIC(14,2)`, incluido el promedio, como fija la regla 28; el promedio se redondea a 2 decimales en cada recálculo (riesgo aceptado: puede desviarse unos centavos con costos fraccionados). Se actualiza en la misma transacción del movimiento, bloqueando su fila (`SELECT ... FOR UPDATE`), lo que serializa los movimientos del mismo producto.

| Movimiento | Efecto sobre el costo promedio | Valor del movimiento |
| --- | --- | --- |
| Entrada con costo | `(valor_acumulado + q × costo) / (cantidad_total + q)`; si no había promedio, el costo de la entrada pasa a ser el promedio y valora todo el stock | `q × costo` |
| Entrada sin costo | No cambia el promedio; las unidades quedan **valoradas al promedio vigente** (provisional) y la entrada queda marcada como pendiente de costo | `q × promedio vigente`; sin valor si no había promedio |
| Ajuste de costo | Ver la fórmula debajo; no cambia ninguna venta pasada | sin cantidad; guarda la diferencia de valor |
| Venta, baja, transferencia enviada, faltante de conteo | No cambia el promedio | `q × promedio vigente` |
| Anulación o devolución de cliente al stock | No cambia el promedio | costo congelado de la venta original (regla 26) |
| Devolución a proveedor | No cambia el promedio | `q × promedio vigente` |
| Transferencia | El promedio es del negocio; no cambia | el mismo valor en ambos lados |

**Ajuste de costo (RF-25).** Sobre una entrada pendiente de cantidad `q` con costo provisional `c_prov` (el que quedó en su movimiento) y costo real `c`:

- `u = min(q, cantidad_total)`: las unidades de esa entrada que todavía se pueden considerar en stock.
- `valor_acumulado = valor_acumulado + u × (c − c_prov)` y `costo_promedio = valor_acumulado / cantidad_total`, redondeado a 2 decimales.
- Si el producto no tenía promedio (`c_prov` nulo), `costo_promedio = c` y `valor_acumulado = cantidad_total × c`.
- La entrada deja de estar pendiente mediante un registro nuevo (`costo_completado`), sin modificar el movimiento original; una entrada solo se completa una vez.

Ejemplo: 10 libras a USD 2,00 y una entrada de 10 libras sin costo (provisional USD 2,00, stock 20, valor 40). Se venden 5 (stock 15, valor 30). Al completar el costo real de USD 3,00: `u = 10`, valor = 30 + 10 × (3,00 − 2,00) = 40 y promedio = 40 / 15 = **USD 2,67**. Las 5 libras vendidas conservan su costo de USD 2,00.

**Entradas pendientes.** La app no avisa ni lista las entradas sin costo (decisión tomada). El kárdex las marca como «sin costo» (filtro `sin_costo=true` en BE-64) y desde allí quien tenga el permiso las completa.

Cada movimiento guarda **cantidad y valor total**; el costo por unidad se deriva (decisión 4). Cuando el stock total del producto llega a cero se reinicia el valor acumulado, de modo que el redondeo no deje residuos.

### 6.4 Descuento atómico y lotes (reglas 4, 8, 17 a 20)

Para cada línea de una venta, baja o transferencia:

1. Convertir la cantidad a unidad base.
2. Elegir lotes del local en orden de caducidad más cercana, con los lotes sin fecha al final, salvo que el usuario haya elegido uno. Los productos sin control de lotes tienen un único lote implícito («sin lote») creado con el producto, de modo que todo movimiento siempre tiene lote.
3. Descontar con una sentencia condicional por lote:
   `UPDATE saldo SET cantidad = cantidad - :q WHERE id = :id AND cantidad >= :q RETURNING cantidad`.
   Si no devuelve fila, se relee y se continúa con el siguiente lote.
4. Si al terminar no se cubrió la cantidad pedida, se revierte toda la transacción y se devuelve `STOCK_INSUFICIENTE`; nunca queda una venta parcial.
5. Un lote vencido (caducidad anterior al día de hoy en la zona de Ecuador) se excluye de la venta y la transferencia (regla 18).

**Orden de bloqueo.** Para evitar interbloqueos, las líneas se agrupan por producto y se procesan siempre en orden ascendente de `producto_id`, y dentro de cada producto por orden de lote. Los reintentos por `deadlock_detected` o `serialization_failure` se hacen una vez en el servidor antes de devolver error.

Nivel de aislamiento: `READ COMMITTED` con las sentencias condicionales anteriores; no se usa `SERIALIZABLE` en la ruta de venta.

### 6.5 Conteos (regla 5)

- Al iniciar un conteo se guarda su `hora_corte` (hora de la base).
- El saldo esperado de cada ítem es la suma de los movimientos con fecha menor o igual al corte, calculada desde el kárdex y no desde `saldo`.
- La diferencia es `contado - esperado_al_corte`, y al aprobar se aplica como un movimiento de ajuste por esa diferencia, sin deshacer lo vendido después del corte.
- Si el ajuste dejara el saldo actual en negativo, se rechaza y se pide repetir el conteo de ese ítem.
- Quien hace el conteo y tiene el permiso de aprobar confirma con una sola operación (RF-29).

### 6.6 Transferencias (decisión 9)

Una transferencia es un documento con dos movimientos vinculados, la salida del origen y la entrada al destino, por el mismo lote y la misma caducidad, guardados en una transacción. Con presentaciones se convierte a unidad base antes. Como ambos locales pertenecen al mismo servicio, no hay coordinación entre servicios.

## 7. Seguridad

### 7.1 Autenticación y sesiones

- Contraseñas con **Argon2id** (parámetros de la guía OWASP vigente); nunca se guardan ni se registran en claro.
- Sesión **opaca**: un token aleatorio de 256 bits cuyo hash SHA-256 se guarda en la tabla `sesion` de `identidad-acceso`, con cuenta, tipo (negocio o administrador), dispositivo, IP, creación, último uso y revocación. Esto permite el cierre remoto «al instante» (RF-09, RF-10) y la caducidad de 30 días sin uso (RF-52). El último uso se actualiza como máximo una vez por hora para no escribir en cada petición. **La introspección no se guarda en caché en el MVP** (decisión tomada), de modo que cerrar una sesión, desactivar a un empleado o cambiar un rol rige desde la siguiente petición. **La sesión del administrador** caduca a los 30 minutos de inactividad y dura 12 horas como máximo, tras lo cual debe volver a ingresar con contraseña y segundo factor; la de los negocios caduca a los 30 días sin uso (RF-52).
- El token viaja en una **cookie HttpOnly, Secure y SameSite**, con protección contra CSRF mediante un encabezado personalizado obligatorio y CORS restringido a los dominios propios, aplicados por el gateway. Es una decisión tomada: no se usa un encabezado `Authorization` con el token en el navegador.
- El administrador usa un dominio, una cookie, un perfil de gateway y un tipo de cuenta independientes; su inicio exige contraseña más un código TOTP (RF-59). El secreto TOTP y los códigos de recuperación se guardan cifrados.
- Limitación de tasa (Bucket4j o equivalente) en el gateway para inicio de sesión, recuperación y cambio de contraseña, además del bloqueo por cuenta de RF-51.

### 7.2 Autorización

- Los permisos viven como constantes en el código de `identidad-acceso` (el catálogo solo cambia con una nueva versión de la app) y se siembran en la tabla `permiso`. Para que los demás servicios los conozcan sin duplicarlos, las constantes están en el módulo compartido `kernel`.
- La introspección devuelve los permisos y locales vigentes de la membresía; el gateway los incluye en el token interno. Por eso un cambio de rol rige desde la siguiente petición.
- Cada caso de uso declara el permiso que exige con una anotación (`@RequierePermiso(VENTAS_ANULAR)`) evaluada por un componente central del `kernel`, y valida el **alcance de local**: el empleado solo opera en sus locales asignados.
- Los permisos reservados al dueño (equipo, roles, dueños, registros, configuración, descarga y baja) están marcados como tales y el servicio de roles impide asignarlos a otro rol.
- Pruebas automáticas recorren la matriz de permisos por rol y por endpoint, y buscan elevación de privilegios (RNF-12).

### 7.3 Aislamiento entre negocios (decisión 13, RNF-06)

Los permisos y el aislamiento se controlan **solo en la aplicación**: no hay seguridad por fila en la base ni roles de base de datos por negocio o por usuario. Es una decisión consciente, porque gestionar roles de base por cada negocio no escala y complica el acceso; el riesgo aceptado es que un error de código podría mostrar datos de otro negocio, así que el código y las pruebas deben cubrirlo.

1. **Un filtro único y obligatorio.** Toda tabla de negocio tiene `negocio_id`. En JPA se usa el discriminador de multiinquilino de Hibernate (`@TenantId`) con un resolvedor que toma el `negocio_id` del token interno, de modo que el filtro se aplica solo a cada consulta y escritura. En el SQL explícito (kárdex y reportes) los repositorios reciben el `negocio_id` como primer parámetro obligatorio, sin sobrecargas que lo omitan.
2. **El negocio solo sale del token.** El `negocio_id` se toma del token interno firmado, nunca del cuerpo, la ruta ni los parámetros de la petición; si la petición trae otro, se ignora o se rechaza.
3. **Reglas de arquitectura.** ArchUnit prohíbe repositorios o consultas nativas que no reciban el `negocio_id` y el acceso directo a `EntityManager` o `JdbcClient` fuera de los repositorios.
4. **Pruebas de acceso cruzado.** En cada servicio, una prueba con dos negocios intenta cada endpoint con datos del otro y debe obtener «no encontrado». Se ejecuta en cada integración continua y bloquea la fusión si falla.
5. **Integridad en la base.** Las llaves foráneas compuestas `(negocio_id, id)` impiden que una fila apunte a otro negocio dentro del mismo esquema.
6. **Roles de base por servicio, no por negocio.** Cada servicio se conecta con un único rol (`identidad_app`, `plataforma_app`, `inventario_app`, `auditoria_app`) con permisos solo sobre su esquema; las migraciones corren con otro rol. Esto separa servicios, no negocios. Dentro del kárdex, el rol solo tiene `INSERT` y `SELECT` (sección 6.2).
7. Los identificadores secuenciales se pueden adivinar, por lo que la protección real es el filtro por negocio y la validación de permisos, no la opacidad del identificador.

### 7.4 Seguridad entre servicios

- Los servicios no tienen puerto público; solo el gateway los alcanza (red privada y reglas de red).
- Las rutas `/internal/**` exigen un **token de servicio**: JWT firmado por el servicio que llama, con audiencia del servicio destino, vigencia de 1 a 5 minutos y la lista de operaciones permitidas. Si la plataforma de despliegue lo ofrece, se suma TLS mutuo.
- El token de usuario interno del gateway no sirve en `/internal/**`, y el de servicio no sirve en las rutas de usuario.
- Las claves de firma se rotan y se publican por un punto de claves; los secretos viven en un gestor de secretos o en variables de entorno cifradas.

### 7.5 Panel del administrador (decisión 14)

El administrador **no tiene acceso a las ventas ni al stock de ningún negocio**, y no existe un modo de soporte con acceso a esos datos: ayuda a los negocios desde las funciones de su panel (alta, estados, trámites con verificación de identidad, correcciones de la ficha y catálogos). Por eso:

- `plataforma` solo guarda y consulta fichas, estados, planes, trámites y catálogos; no hay endpoints `/internal/soporte/**` ni rol de lectura sobre `inventario`.
- Las únicas llamadas de `plataforma` a otros servicios son las del alta (crear cuenta, local y categorías), los cambios de cuenta de un trámite verificado, el cambio de estado y la exportación solicitada por un dueño.
- Una prueba falla si un controlador de la superficie `/admin/api/v1/**` expone datos de ventas, stock, productos o clientes.

### 7.6 Registros inalterables

`registro_accion` y `registro_admin` (en `auditoria`) e `intento_ingreso` (en `identidad`) son de solo inserción, con las mismas protecciones que el kárdex. El registro del administrador incluye las altas, suspensiones, reactivaciones, bajas, restablecimientos, y cambios de tarifas, planes y catálogos (RF-59). Los datos personales no se copian a los registros más de lo necesario (RNF-09). Como los registros de acciones llegan por eventos con entrega al menos una vez, el consumidor es idempotente y no hay pérdida ni duplicados.

### 7.7 Otros controles

- TLS en todo el tránsito; cifrado en reposo de la base y del almacenamiento de objetos (RNF-05).
- Cabeceras de seguridad, tamaño máximo de petición y de archivo, y validación del tipo real de los archivos subidos (fotos y Excel).
- Dependencias revisadas en la integración continua (OWASP Dependency-Check o similar).
- Los mensajes de error no revelan si un correo existe en la recuperación de acceso.

## 8. Reglas de dominio en código

### 8.1 Validadores ecuatorianos

- **RUC:** 13 dígitos, provincia (01 a 24 o 30), terminación `001` y dígito verificador según el tercer dígito (persona natural con el algoritmo de la cédula, módulo 10; sociedad privada, módulo 11; entidad pública, módulo 11 con sus propios coeficientes). Se escribe como una clase de dominio del `kernel` con **vectores de prueba reales** del SRI y casos límite; los coeficientes exactos se verifican contra la documentación oficial antes de implementar.
- **Cédula:** 10 dígitos, provincia válida y dígito verificador de módulo 10. En clientes se usa para validar cuando el tipo es cédula o RUC; el pasaporte no se valida.
- **Contraseñas comunes:** lista empaquetada y comparación sin distinguir mayúsculas.

### 8.2 IVA y precios (regla 12, regla 23)

- `tarifa_iva` (dueño: PL) con porcentaje, fecha de inicio y estado; IV resuelve la tarifa vigente de un producto a la fecha de la venta, en la zona de Ecuador, con su copia local.
- Línea de venta: `base = precio_sin_iva × cantidad − descuento`; `iva = round(base × tarifa, 2)` por línea; el total es la suma de líneas ya redondeadas.
- La utilidad de la línea es `base − costo congelado`, o «no disponible» si no hay costo.
- El cálculo se implementa como una función pura, con pruebas de propiedades (por ejemplo, el total siempre es la suma de líneas) y pruebas de casos de redondeo. El documento general indica que un contador debe validarlo por régimen.

### 8.3 Tiempo (decisiones 11 y 12)

- La JVM y la sesión de la base trabajan en UTC. Un `Clock` inyectado reemplaza a `Instant.now()` para poder probar.
- «Hoy» y los cortes del panel se calculan con `America/Guayaquil`. Un producto vence al terminar el día de su fecha de caducidad en esa zona.
- El API devuelve instantes en formato ISO-8601 con `Z`; la conversión a hora local la hace el cliente.

## 9. Procesos en segundo plano

### 9.1 Notificaciones por correo

Los servicios publican `CorreoSolicitado` desde su bandeja de salida; `auditoria-notificaciones` lo consume, lo guarda en `correo_pendiente` y lo envía con reintentos y retroceso exponencial. Cubre enlaces de recuperación, avisos de bloqueo, cambios de dueño o de correo y avisos de IVA reemplazado. Nunca se envían contraseñas temporales por este medio (RF-60).

### 9.2 Revisión nocturna de saldos (decisión 1)

Compara en `inventario-ventas`, por negocio, `saldo` con la suma del kárdex y registra cualquier diferencia como métrica y alerta. No corrige sola: una diferencia es un defecto que se investiga.

### 9.3 Descarga de información del negocio (RF-45)

PL recibe la solicitud del dueño, pide a IA e IV que generen su parte de forma asíncrona (CSV por entidad), arma un paquete comprimido en el almacenamiento de objetos y entrega un enlace prefirmado de vigencia corta. Solo los dueños pueden pedirla y queda en el registro de acciones. La baja del negocio la solicita el dueño (`solicitud_baja`) y la ejecuta el administrador; un negocio dado de baja no permite ingresar, por lo que los dueños deben descargar antes.

### 9.4 Reenvío de eventos y limpieza

Cada servicio ejecuta el proceso de reenvío de su bandeja de salida. Sesiones vencidas y revocadas antiguas, tokens de recuperación usados o vencidos, eventos ya procesados y enviados, y exportaciones y cargas viejas se depuran periódicamente. El kárdex y los registros inalterables nunca se depuran.

## 10. Convenciones de la API

- **Rutas por servicio** detrás del gateway: `/api/v1/identidad/**` y `/api/v1/equipo/**` hacia IA; `/api/v1/negocio/**` hacia PL; `/api/v1/inventario/**`, `/api/v1/catalogo/**`, `/api/v1/ventas/**` y `/api/v1/clientes/**` hacia IV; `/api/v1/auditoria/**` hacia AN. La superficie del administrador usa `/admin/api/v1/**`. El cliente solo conoce el gateway.
- **Versionado** por ruta (`/api/v1`). Un cambio incompatible exige una versión nueva.
- **Errores** en `application/problem+json` (RFC 9457) con un `code` estable (por ejemplo `STOCK_INSUFICIENTE`, `PERMISO_DENEGADO`, `NEGOCIO_SUSPENDIDO`, `RUC_INVALIDO`, `CODIGO_DUPLICADO`, `CAMBIO_CONTRASENA_REQUERIDO`) y un mensaje en español en lenguaje cotidiano (RNF-01). El cliente decide su comportamiento por el `code`, no por el texto. Los errores de un servicio caído o lento se traducen en `SERVICIO_NO_DISPONIBLE`, sin exponer detalles.
- **Cliente desactualizado:** cada petición lleva `X-App-Version`; si es menor que la mínima soportada, el gateway responde `426` con el código `CLIENTE_DESACTUALIZADO` (BE-97).
- **Idempotencia:** los documentos llevan `operacion_id` en el cuerpo; un reintento devuelve el resultado original.
- **Paginación** por cursor (kárdex, ventas, registros), con límite máximo por página.
- **Dinero y cantidades** como cadenas decimales en JSON (`"12.50"`) para no perder exactitud; nunca como números de coma flotante.
- **Filtrado por permisos** en la respuesta: sin permiso de costos, los campos de costo, utilidad y valor de inventario no se envían.
- **Contrato:** un OpenAPI por servicio, versionado en el repositorio; las pruebas de contrato fallan si cambia sin querer. De ellos se generan los clientes tipados de la PWA y del panel.
- **Sin agregación entre servicios en el cliente:** cada pantalla debe resolverse con las llamadas a un solo servicio siempre que se pueda; si una pantalla necesita datos de dos servicios, el gateway no los combina: se resuelve con una copia de lectura o con dos llamadas del cliente.
- **Compresión, caché condicional (ETag) y respuestas ligeras** para redes lentas (RNF-02, RNF-11): las listas devuelven solo los campos necesarios, y el catálogo admite sincronización incremental por fecha de modificación.
- **Subida de fotos:** el cliente las comprime y las sube a una URL prefirmada; el backend valida tipo y tamaño y guarda solo la referencia.

## 11. Requerimientos no funcionales aplicados al backend

| RNF | Qué debe cumplir el backend | Cómo se verifica |
| --- | --- | --- |
| RNF-02, 03 | Respuestas en menos de 500 ms en el percentil 95 para las rutas de venta y consulta, contando el salto del gateway y la introspección, con 2.000 productos y 50.000 movimientos; las pantallas completas en menos de 2 s | Pruebas de carga con k6 o Gatling sobre datos sintéticos |
| RNF-05 | TLS, cifrado en reposo, contraseñas con Argon2id, sesiones revocables, tokens internos firmados | Revisión de seguridad antes del lanzamiento |
| RNF-06 | Filtro obligatorio por negocio en el código de cada servicio, con pruebas cruzadas entre dos negocios | Pruebas automáticas en cada integración continua |
| RNF-07 | Respaldo continuo (archivado de WAL con recuperación a un punto en el tiempo) con pérdida máxima de 1 hora | Simulacro de restauración trimestral |
| RNF-08 | 99,5 % mensual con al menos dos réplicas de `gateway`, `identidad-acceso` e `inventario-ventas`; comprobaciones de salud y de preparación; despliegues sin interrupción | Monitoreo continuo y alertas |
| RNF-09 | Recoger solo los datos necesarios; registrar quién accede a datos personales; procedimiento de notificación en 5 días | Revisión legal |
| RNF-12 | Autorización siempre en el servidor, también dentro de cada servicio y no solo en el gateway | Pruebas de permisos por rol y por endpoint |
| Observabilidad | Identificador de correlación en logs, eventos y llamadas; trazas distribuidas; métricas por servicio (latencia, errores, antigüedad de la bandeja de salida y de las colas) | Un panel de control y alertas por servicio antes del lanzamiento |

## 12. Calidad y pruebas

- **Pirámide:** muchas pruebas unitarias del dominio (kárdex, costo, IVA, validadores), pruebas de integración con PostgreSQL y RabbitMQ reales vía Testcontainers para cada servicio, pruebas de contrato entre servicios y pocas pruebas de extremo a extremo con todos los servicios levantados.
- **Concurrencia (obligatoria):** 50 ventas simultáneas del mismo producto con stock para 10 deben dejar exactamente 10 vendidas y 40 rechazadas, saldo cero y kárdex coherente; el mismo `operacion_id` enviado 10 veces en paralelo crea un solo documento.
- **Propiedades del kárdex:** tras cualquier secuencia aleatoria de operaciones válidas, el `saldo` coincide con la suma del kárdex, nunca es negativo y el valor total del inventario coincide con la suma de sus movimientos (con jqwik o similar).
- **Contratos:** cada API y cada evento tiene pruebas de contrato del productor y de los consumidores; un cambio incompatible rompe la integración continua.
- **Eventos:** pruebas de entrega duplicada, desordenada y con el consumidor caído; la bandeja de salida no pierde ni repite efectos.
- **Alta de negocio:** pruebas de cada paso con fallos inyectados (IA caído, correo ya usado, reintento) y de que el RUC no se pierde ni se duplica.
- **Seguridad:** acceso cruzado entre negocios, matriz de permisos, intentos de elevación, tokens internos falsificados o vencidos, bloqueo de cuenta, caducidad y revocación de sesiones.
- **Arquitectura:** ArchUnit y Spring Modulith comprueban los límites de módulos dentro de `inventario-ventas`; otra prueba comprueba que ningún servicio acceda al esquema de otro.
- **Migraciones:** una prueba aplica todas las migraciones sobre una base vacía y comprueba que el rol de la aplicación no pueda hacer `UPDATE` ni `DELETE` sobre el kárdex.
- **Integración continua** (por ejemplo GitHub Actions): compilar solo los servicios afectados, pruebas, análisis estático, revisión de dependencias y cobertura. La rama principal solo acepta cambios con la integración en verde.
- **Datos de prueba:** un generador de negocios sintéticos (2.000 productos y 50.000 movimientos) para las pruebas de rendimiento.

## 13. Estructura del proyecto y entorno local

```text
backend/
  pom.xml                        # padre Maven multimódulo
  docker-compose.yml             # PostgreSQL, RabbitMQ, almacenamiento de objetos y correo de pruebas
  contratos/                     # OpenAPI y esquemas de eventos de cada servicio
  kernel/                        # dinero, cantidades, reloj, errores, permisos, token interno,
                                 # bandeja de salida, consumidor idempotente, validadores
  gateway/
  identidad-acceso/
  plataforma/
  inventario-ventas/
    src/main/java/ec/stockapp/inventario/
      catalogo/  cargaexcel/  inventario/  ventas/  clientes/  locales/
  auditoria-notificaciones/
  e2e/                           # pruebas de extremo a extremo
```

El `kernel` contiene solo código técnico y reglas puras compartidas; **nunca** entidades de dominio de un servicio, para no volver a acoplarlos. Cada servicio es un proyecto Spring Boot con su propia imagen y sus migraciones Flyway en `src/main/resources/db/migration`.

**Despliegue (decisión tomada): AWS, en una región de Sudamérica (São Paulo, la más cercana a Ecuador).**

| Necesidad | Servicio |
| --- | --- |
| Contenedores de los servicios y del gateway | Amazon ECS con Fargate, con réplicas, despliegues graduales y comprobaciones de salud; sin Kubernetes propio |
| Base de datos | Amazon RDS para PostgreSQL, Multi-AZ, con respaldo continuo y recuperación a un punto en el tiempo (RNF-07) |
| Mensajería | Amazon MQ para RabbitMQ, administrado |
| Fotos y exportaciones | Amazon S3 privado con URL prefirmadas y CloudFront para servir las fotos |
| Correo | Amazon SES |
| Secretos | AWS Secrets Manager (claves de firma, credenciales de base de datos y de correo) |
| Entrada y red | Balanceador de carga con TLS, WAF y red privada para servicios, base de datos y mensajería |
| Observabilidad | CloudWatch y OpenTelemetry |

Los nombres de producto son los vigentes al escribir este documento y se confirman al aprovisionar. La infraestructura se define como código (por ejemplo Terraform o AWS CDK) para poder recrear cada entorno.

**Nombres provisionales (decisión tomada).** El proyecto arranca con nombres de trabajo: paquete raíz `ec.stockapp`, artefactos con el prefijo `stock-app`. El nombre comercial, los dominios y la identidad visual se definen antes del piloto; los dominios y los nombres visibles viven en la configuración por entorno, de modo que cambiarlos después es barato.

El entorno local se levanta con `docker compose up` y un comando para ejecutar los servicios; un perfil `dev` precarga un negocio de ejemplo en todos los servicios.

## 14. Preparado para la fase 2 y fuera del MVP

El modelo debe admitir estos cambios sin migraciones destructivas, pero no se construyen en el MVP:

| Fase 2 | Cómo lo prepara el MVP |
| --- | --- |
| Varios negocios por cuenta (RF-76) | `cuenta` y `membresia` ya están separadas; solo se levanta la restricción |
| Planes de pago y límites (RF-72) | `negocio` ya tiene plan y estado en PL; los límites se leen de la tabla de planes |
| Facturación electrónica (RF-63) | `venta` guarda la tarifa de IVA y la identificación del cliente; se agrega un servicio `facturacion` que consume `VentaRegistrada` |
| Ventas a crédito (RF-65) | `venta` y `cliente` están separados del cobro; se agrega un módulo de cuentas por cobrar |
| Proveedores y compras (RF-67) | El proveedor de las entradas es hoy texto libre; pasa a una entidad con migración de datos |
| Caja y pago dividido (RF-68) | La forma de pago es un campo de la venta; pasa a una tabla de pagos por venta |
| Recuperación del dueño por correo (RF-77) | Se reutiliza el enlace de recuperación de BE-07 |
| Alertas por correo (RF-75) | AN ya envía correos; IV solo publica el evento |
| Variantes (decisión pendiente) | Un campo opcional `producto_padre_id` se agregaría sin tocar el kárdex |

Para esta fase, `inventario-ventas` debe publicar desde el MVP los eventos `VentaRegistrada`, `VentaAnulada` y `MovimientoRegistrado`, aunque nadie los consuma todavía.

Fuera del backend en todas las fases por ahora: uso sin conexión (el documento general lo excluye).

## 15. Hitos de construcción sugeridos

Cada hito termina con pruebas en verde y se puede demostrar con la API.

1. **Cimientos.** Repositorio multimódulo, integración continua, `docker compose`, `kernel` (dinero, cantidades, reloj, errores, token interno, bandeja de salida y consumidor idempotente), filtro obligatorio por negocio con su prueba de acceso cruzado, roles de base por servicio, trazas y correlación.
2. **Gateway e `identidad-acceso`.** Cuentas, sesiones, introspección, token interno, bloqueo, recuperación, roles, permisos, equipo y registro de ingresos.
3. **`auditoria-notificaciones`.** Registro de acciones y envío de correos desde eventos (se necesita pronto para la recuperación de acceso).
4. **`plataforma`.** Administradores con 2FA, catálogos globales, tarifas, alta de negocios con su saga (con un `inventario-ventas` mínimo para crear locales), trámites de soporte y registro del administrador.
5. **`inventario-ventas`: catálogo.** Locales, productos, categorías, unidades, presentaciones, códigos y búsqueda.
6. **`inventario-ventas`: inventario.** Kárdex, saldos, costo promedio, lotes, entradas, bajas, transferencias, conteos y la revisión nocturna, con las pruebas de concurrencia y de propiedades.
7. **`inventario-ventas`: ventas y clientes.** Venta con IVA y descuentos, devoluciones, anulaciones, historial, panel y clientes.
8. **Carga con Excel y descarga de información.**
9. **Endurecimiento.** Revisión de seguridad, pruebas de carga, simulacro de restauración, fallos inyectados y observabilidad.

El hito 1 se debe cerrar antes de escribir cualquier servicio de negocio, porque el aislamiento, los eventos y el kárdex son difíciles de corregir una vez que hay datos.

## 16. Decisiones técnicas pendientes

No quedan decisiones técnicas pendientes. Las decisiones de infraestructura, sesión, versiones, nombres provisionales y operación quedaron registradas en las secciones de este documento y en las decisiones 17 a 20 del documento general. Lo que se descubra al construir se agrega aquí.
