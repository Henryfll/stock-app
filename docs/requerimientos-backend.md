# Requerimientos del backend: app de control de inventarios

23 de diciembre de 2026 · Henry Llamuca

Este documento deriva de [requerimientos-app-inventarios.md](requerimientos-app-inventarios.md), que sigue siendo la fuente de verdad del producto. Aquí se traduce lo definido a lo que debe construir el backend: stack, arquitectura, modelo de datos, algoritmos críticos, seguridad, API y calidad. Los identificadores RF, RNF, reglas y decisiones (por ejemplo «regla 17» o «decisión 8») remiten al documento general; si allí se renumera, este se actualiza.

Los otros dos documentos de la serie (PWA y panel de administración) consumirán el contrato de API que se define aquí.

## 1. Alcance del backend

El backend es una sola aplicación Java con PostgreSQL que:

- Atiende **dos superficies de API** con autenticación y dominio separados: la de negocios (PWA de dueños y empleados) y la de la plataforma (panel del administrador).
- Es la **única autoridad** de reglas de negocio, permisos y cálculos (RNF-12). Los clientes solo presentan y capturan.
- Lleva el kárdex como fuente de verdad del stock, el costo y la utilidad (reglas 1 a 28).
- Garantiza el aislamiento entre negocios en la capa de datos (decisión 13, RNF-06).

Fuera del backend del MVP (ver sección 14): facturación electrónica, planes de pago, caja, compras, reportes avanzados y alertas por correo.

## 2. Stack tecnológico

| Capa | Elección | Motivo |
| --- | --- | --- |
| Lenguaje | Java 21 LTS como mínimo (Java 25 LTS si el hosting lo soporta al iniciar) | Hilos virtuales, `record`, `sealed`, patrones; soporte a largo plazo |
| Framework | Spring Boot (última versión estable de la serie 3.5 o 4.x al iniciar el proyecto) | Estándar de la industria, Spring Security y Spring Data maduros |
| Modularidad | Spring Modulith | Verifica los límites entre módulos en las pruebas y da eventos internos transaccionales |
| Base de datos | PostgreSQL 17 (mínimo 16) | Seguridad por fila (RLS), `NUMERIC` exacto, transacciones robustas, `timestamptz` |
| Acceso a datos | Spring Data JPA (Hibernate) para el CRUD; `JdbcClient` con SQL explícito para el kárdex y los reportes | El CRUD se escribe rápido y las rutas críticas (descuento atómico, saldos, cortes) se controlan con SQL |
| Migraciones | Flyway, scripts SQL versionados | La seguridad por fila, los permisos de la base y los disparadores se versionan como SQL |
| Seguridad | Spring Security 6; Argon2id para contraseñas; TOTP para el administrador | Ver sección 7 |
| Validación | Jakarta Validation más validadores propios (RUC, cédula) | Mensajes en español |
| API | REST con JSON, OpenAPI 3 generado con springdoc | El contrato alimenta los clientes de la PWA y del panel |
| Excel | Apache POI con lectura en streaming para `.xlsx` y generación de la plantilla | Estándar para leer y escribir Excel desde Java |
| Correo | Spring Mail con un proveedor SMTP o API transaccional (por decidir) | Enlaces de recuperación y avisos |
| Fotos | Almacenamiento de objetos compatible con S3, con URL prefirmadas | La base no guarda binarios |
| Tareas programadas | `@Scheduled` con ShedLock sobre PostgreSQL | Evita que dos instancias ejecuten la misma tarea |
| Observabilidad | Spring Boot Actuator, Micrometer, logs JSON y OpenTelemetry | Monitoreo para el 99,5 % (RNF-08) |
| Compilación | Maven, con `-parameters` y Java toolchain fijo | Reproducible y conocido |
| Pruebas | JUnit 5, AssertJ, Testcontainers (PostgreSQL real), ArchUnit y REST Assured | Las pruebas de RLS y de concurrencia exigen una base real, no H2 |
| Empaquetado | Imagen de contenedor con un solo artefacto; configuración por variables de entorno (12-factor) | Despliegue en cualquier nube |

**Convenciones.** Nombres de dominio en español sin tildes (`Venta`, `Producto`, `Kardex`, tablas `venta`, `movimiento_kardex`); los sufijos técnicos y los términos de framework en inglés. El `groupId` y el paquete raíz (propuesta: `ec.stockapp`) se fijan al crear el proyecto.

## 3. Arquitectura

### 3.1 Monolito modular

Un solo artefacto desplegable, dividido en módulos con límites verificados por Spring Modulith. Es lo adecuado para un equipo pequeño y un MVP, y permite extraer un módulo después sin reescribir.

| Módulo | Responsabilidad | RF principales |
| --- | --- | --- |
| `identidad` | Cuentas, contraseñas, sesiones, bloqueo, recuperación, términos, 2FA del administrador | RF-10, 46, 47, 49 a 54, 59 |
| `acceso` | Roles, catálogo de permisos, membresías, equipo, locales asignados | RF-03 a 09, 11, 12 |
| `negocio` | Ficha del negocio, locales, tipos de negocio, precarga, recorrido guiado | RF-01, 13, 39 a 42 |
| `catalogo` | Productos, categorías, unidades, presentaciones, códigos de barras, duplicar, búsqueda | RF-14 a 19, 22, 23 |
| `cargaexcel` | Plantilla y carga inicial en dos pasos (validar y confirmar) | RF-20, 21 |
| `inventario` | Kárdex, saldos, costo promedio, lotes, entradas, bajas, transferencias, conteos, alertas | RF-02, 24 a 30 |
| `ventas` | Ventas, descuentos, IVA, devoluciones, anulaciones, historial y panel | RF-31 a 35, 37 |
| `clientes` | Clientes de cada negocio | RF-36 |
| `impuestos` | Tarifas de IVA con fecha de vigencia | RF-38 |
| `plataforma` | Alta y ciclo de vida de negocios, soporte, catálogos globales, planes, registro del administrador | RF-48, 55 a 62 |
| `auditoria` | Registro de acciones, de ingresos y del administrador | RF-43, 53, 59 |
| `compartido` | Dinero y cantidades, reloj, errores, idempotencia, correo (bandeja de salida), tenant | RF-44 |

**Reglas de dependencia:** `ventas` e `inventario` se comunican por una interfaz pública de `inventario` (la venta pide movimientos, nunca toca sus tablas); `auditoria` se alimenta con eventos de dominio; ningún módulo lee las tablas de otro. ArchUnit y Spring Modulith lo hacen cumplir en la compilación.

Dentro de cada módulo: `api` (controladores y DTO), `aplicacion` (casos de uso transaccionales), `dominio` (entidades y reglas puras, sin Spring) e `infraestructura` (repositorios y SQL). Las reglas del kárdex, del IVA y de los permisos se escriben en el dominio, sin dependencias, para probarlas rápido.

### 3.2 Dos superficies, un código

| | API de negocios | API de la plataforma |
| --- | --- | --- |
| Ruta base | `/api/v1` | `/admin/api/v1` |
| Cliente | PWA de dueños y empleados | Panel del administrador |
| Dominio y sesiones | Propios de la PWA | Propios del panel, sin compartir cookies ni cuentas |
| Cadena de seguridad | Sesión de negocio y permisos del rol | Sesión de administrador con 2FA |
| Acceso a la base | Rol `app_negocio`, sujeto a seguridad por fila | Rol `app_plataforma`, con acceso completo (decisión 14) |

Ambas viven en el mismo artefacto, con dos cadenas de filtros de Spring Security y dos fuentes de datos. Se ejecuta con dos perfiles (`negocios` y `plataforma`): al inicio puede ser una sola instancia con ambos, pero el diseño permite desplegarlas por separado para que un fallo del panel no comprometa la API de los negocios y para dar a cada una solo las credenciales de base que necesita.

## 4. Requerimientos funcionales del backend

Cada fila resume lo que el backend debe exponer y garantizar. Los criterios de aceptación detallados siguen en el documento general. «Endpoints» son propuestas de recurso, no el contrato final.

### 4.1 Identidad y sesiones

| ID | Requerimiento | Notas |
| --- | --- | --- |
| BE-01 | Iniciar sesión con correo y contraseña, y emitir una sesión | RF-46; devuelve el estado de términos y de contraseña temporal |
| BE-02 | Forzar el cambio de contraseña temporal y la aceptación de términos antes de cualquier otra operación | RF-46, 49; el token de una cuenta con cambio pendiente solo accede a esos dos endpoints; se guarda la fecha y la versión de los términos |
| BE-03 | Validar contraseñas: 8 caracteres como mínimo y no estar entre las más comunes | RF-49; lista de contraseñas comunes empaquetada como recurso; la temporal caduca a los 7 días sin usarse |
| BE-04 | Bloquear la cuenta 15 minutos tras 5 intentos fallidos y avisar por correo a los dueños | RF-51; el contador vive en la base, no en memoria |
| BE-05 | Gestionar sesiones: listar dispositivos, cerrar una o todas, caducar a los 30 días sin uso | RF-10, 52; la revocación debe aplicar en la siguiente petición |
| BE-06 | Cambiar la propia contraseña, cerrando las demás sesiones | RF-50 |
| BE-07 | Recuperar el acceso con un enlace de un solo uso y 1 hora de vigencia | RF-54; solo se guarda el hash del token |
| BE-08 | Registrar cada ingreso (fecha, dispositivo, resultado) y exponerlo al dueño | RF-53 |

### 4.2 Equipo, roles y permisos

| ID | Requerimiento | Notas |
| --- | --- | --- |
| BE-10 | Crear empleados con contraseña temporal, rol y locales; el correo es único en la plataforma | RF-03 |
| BE-11 | Cambiar locales, rol o estado de un empleado; los cambios rigen desde la siguiente petición | RF-04, 06, 09 |
| BE-12 | Gestionar roles a partir del catálogo de permisos; el rol Dueño no se edita ni se desactiva; los permisos reservados no se asignan a otros roles | RF-05 |
| BE-13 | Nombrar y quitar dueños garantizando al menos uno por negocio y avisando a los demás | RF-07; la regla se protege con una restricción transaccional, no solo en código |
| BE-14 | Restablecer contraseña y cambiar el correo de un empleado con aviso al correo anterior | RF-11, 12 |
| BE-15 | Resolver en cada petición el negocio, el local activo y los permisos efectivos, y rechazar lo que no corresponda | RF-13, RNF-12; el catálogo de permisos vive en el código y se siembra en la base |
| BE-16 | Rechazar toda petición de un negocio suspendido o dado de baja con un error específico que lleve los datos de contacto | RF-48 |

### 4.3 Plataforma (administrador)

| ID | Requerimiento | Notas |
| --- | --- | --- |
| BE-20 | Dar de alta un negocio, su primer local y su primer dueño en una sola transacción | RF-55; valida RUC (sección 8.1), unicidad del RUC y del correo; precarga datos y categorías sugeridas (RF-41) |
| BE-21 | Buscar negocios por nombre, dueño o estado; suspender, reactivar y dar de baja | RF-56, 62; la baja nunca borra datos |
| BE-22 | Reemplazar dueño, corregir RUC, razón social o tipo de contribuyente, y atender recuperación como trámite con verificación | RF-57, 58, 60; cada trámite guarda quién verificó qué y cuándo, sin copia de documentos |
| BE-23 | Administrar catálogos globales: formas de pago, tipos de negocio, tarifas de IVA y datos de contacto de soporte | RF-38, 40, 61, 48 |
| BE-24 | Consultar datos de un negocio solo si un dueño dio el acceso de soporte, en modo de solo lectura, registrando cada acceso | RF-48; el dueño puede dar y quitar el acceso en cualquier momento |
| BE-25 | Proteger a los administradores con contraseña más TOTP y permitir que uno restablezca al otro | RF-59; los administradores se crean por script, sin pantalla de registro |
| BE-26 | Mantener un registro del administrador que no se pueda editar ni borrar | RF-59; ver sección 7.5 |

### 4.4 Negocio y locales

| ID | Requerimiento | Notas |
| --- | --- | --- |
| BE-30 | Crear, editar y desactivar locales; desactivar solo con stock cero | RF-01, regla 16 |
| BE-31 | Completar y editar la ficha del negocio, con el RUC, la razón social y el tipo de contribuyente solo de lectura para el dueño | RF-39 |
| BE-32 | Cambiar el tipo de negocio sin modificar productos existentes | RF-40 |
| BE-33 | Guardar si el usuario ya vio o saltó el recorrido guiado | RF-42; es un dato por cuenta, no genera movimientos |
| BE-34 | Descargar toda la información del negocio y registrar la solicitud de baja | RF-45; ver sección 9.3 |

### 4.5 Catálogo

| ID | Requerimiento | Notas |
| --- | --- | --- |
| BE-40 | CRUD de productos con eliminación lógica solo con stock cero en todos los locales | RF-14, regla 7; el campo costo es solo costo inicial y sugerido |
| BE-41 | Ocultar el costo a quien no tenga el permiso de ver costos y utilidad, también en las respuestas de la API | RF-14, 27, 34; se filtra en el servidor, no en el cliente |
| BE-42 | CRUD de categorías de un nivel, unidades del catálogo y propias, y presentaciones con equivalencia | RF-15, 16, 17 |
| BE-43 | Asignar códigos de barras: uno principal y adicionales, únicos en el negocio y no reutilizables; generar el código interno `P000123` | RF-18, regla 25 |
| BE-44 | Buscar por nombre o código con respuesta en menos de 1 segundo con 2.000 ítems | RF-22; índice por código exacto y búsqueda de texto con `pg_trgm` |
| BE-45 | Resolver un código a su ítem (producto o presentación) y su cantidad base | RF-23 |
| BE-46 | Duplicar un producto sin stock, kárdex ni códigos | RF-19 |
| BE-47 | Calcular el precio final con la tarifa de IVA vigente y devolverlo junto al precio sin IVA | RF-14, regla 12 |

### 4.6 Carga inicial con Excel

| ID | Requerimiento | Notas |
| --- | --- | --- |
| BE-50 | Generar y servir la plantilla de Excel | RF-20 |
| BE-51 | Validar el archivo sin guardar y devolver los errores por fila | RF-20; se guarda un registro de carga con el resultado |
| BE-52 | Confirmar la carga de forma idempotente | RF-20, regla 11; la clave del producto es su código principal; el stock inicial se carga una sola vez por producto, local y lote y las filas repetidas se marcan «ya cargado» |
| BE-53 | Crear las categorías que no existan y avisarlo en el resultado | RF-20 |

### 4.7 Inventario

| ID | Requerimiento | Notas |
| --- | --- | --- |
| BE-60 | Registrar entradas con local, cantidad (base o presentación), costo, lote y caducidad | RF-24; sin permiso de costos se guarda sin costo; lote automático si el producto lo usa y no se digita |
| BE-61 | Completar el costo faltante de una entrada con un ajuste de costo hacia adelante | RF-25, regla 15 |
| BE-62 | Registrar bajas con motivo obligatorio | RF-26 |
| BE-63 | Transferir entre locales de forma atómica y conservando el lote | RF-02, reglas 10 y 19 |
| BE-64 | Consultar el kárdex por producto, local y lote, con paginación | RF-27 |
| BE-65 | Definir stock mínimo por local y listar lo que hay que reponer | RF-28 |
| BE-66 | Hacer conteos con hora de corte, comparar con el kárdex a esa hora y ajustar tras la aprobación | RF-29, regla 5; ver sección 6.5 |
| BE-67 | Controlar lotes y caducidad por producto, y listar lo vencido y lo próximo a vencer | RF-30, reglas 17 a 21; el plazo de aviso es configurable |
| BE-68 | Mantener el costo promedio del producto, único para el negocio | regla 2, decisión 4; ver sección 6.3 |
| BE-69 | Revisar cada noche que los saldos coincidan con la suma del kárdex | decisión 1; ver sección 9.2 |

### 4.8 Ventas

| ID | Requerimiento | Notas |
| --- | --- | --- |
| BE-70 | Registrar una venta con varias líneas, descuento por línea, presentación, lote, cliente opcional y una forma de pago | RF-31; stock insuficiente devuelve un error de negocio y no guarda nada |
| BE-71 | Calcular el IVA por línea sobre el valor descontado, redondeado al centavo, y guardar la tarifa aplicada | regla 12 |
| BE-72 | Congelar en cada línea el precio y el costo del momento y calcular la utilidad | regla 3; sin costo, la utilidad es «no disponible» y no se suma (regla 15) |
| BE-73 | Avisar cuando el precio queda bajo el costo, sin bloquear | regla 6; el servidor devuelve la advertencia y el cliente confirma |
| BE-74 | Registrar devoluciones de cliente (con o sin regreso al stock) y a proveedor | RF-32, reglas 14 y 26 |
| BE-75 | Anular una venta con un documento vinculado y movimientos inversos | RF-33; la venta original no se modifica |
| BE-76 | Listar y detallar ventas según el permiso de ver todas o solo las propias | RF-35 |
| BE-77 | Entregar los totales del panel por local y fecha, coherentes con los movimientos | RF-34 |
| BE-78 | Mostrar el aviso de que el registro no reemplaza la factura y guardar su aceptación | RF-37 |

### 4.9 Clientes, impuestos y auditoría

| ID | Requerimiento | Notas |
| --- | --- | --- |
| BE-80 | CRUD de clientes por negocio, con identificación única dentro del negocio y desactivación en lugar de borrado | RF-36 |
| BE-81 | Resolver la tarifa de IVA vigente a una fecha y, al desactivar una tarifa, reasignar los productos a la que indicó el administrador | RF-38, regla 23 |
| BE-82 | Registrar las acciones sensibles con usuario, local, fecha y valores anterior y nuevo | RF-43 |
| BE-83 | Garantizar la idempotencia de todo documento por su identificador de operación | RF-44, decisión 8; ver sección 6.1 |

## 5. Modelo de datos

### 5.1 Convenciones

- Claves primarias `BIGINT GENERATED ALWAYS AS IDENTITY` (decisión 15). Los números secuenciales son por plataforma; si se quiere un número de venta consecutivo por negocio, se agrega como columna aparte con una tabla de contadores. El `operacion_id` (UUID) es una columna distinta y nunca la clave.
- Fechas y horas en `timestamptz` guardadas en UTC con la hora de la base (`now()`), no la del cliente (regla 27). Fechas sin hora (caducidad, vigencia de tarifas) en `date`.
- Dinero y cantidades en `NUMERIC(14,2)` (regla 28). En Java, `BigDecimal` con `RoundingMode.HALF_UP` y objetos de valor `Dinero` y `Cantidad`; nunca `double`.
- Toda tabla de negocio lleva `negocio_id NOT NULL` con índice que lo incluye como primer campo, y llaves foráneas compuestas `(negocio_id, id)` cuando se pueda, para que una fila no apunte a otro negocio.
- Inactivar en lugar de borrar: columna `estado` o `activo`; sin `DELETE` en las tablas de dominio (regla 7).
- Columnas de auditoría técnica: `creado_en`, `creado_por`, `actualizado_en` y `version` (bloqueo optimista) en las tablas de CRUD.

### 5.2 Entidades principales

```mermaid
erDiagram
  NEGOCIO ||--o{ LOCAL : tiene
  NEGOCIO ||--o{ MEMBRESIA : tiene
  CUENTA ||--o{ MEMBRESIA : participa
  ROL ||--o{ MEMBRESIA : define
  ROL ||--o{ ROL_PERMISO : incluye
  MEMBRESIA ||--o{ MEMBRESIA_LOCAL : asignada
  NEGOCIO ||--o{ PRODUCTO : tiene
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

| Grupo | Tablas | Notas |
| --- | --- | --- |
| Identidad | `cuenta`, `sesion`, `intento_ingreso`, `token_recuperacion`, `aceptacion_terminos` | `cuenta.tipo` distingue negocio de administrador; el correo es único (en minúsculas) en toda la plataforma |
| Acceso | `membresia`, `membresia_local`, `rol`, `rol_permiso`, `permiso` | La cuenta y la membresía están separadas desde el MVP (RF-76), con una restricción de una sola membresía por cuenta que se puede levantar en la fase 2 |
| Negocio | `negocio`, `local`, `tipo_negocio`, `tipo_negocio_categoria`, `solicitud_baja` | `negocio.ruc` con índice único global, sin importar el estado |
| Catálogo | `producto`, `categoria`, `unidad`, `presentacion`, `codigo_barras`, `secuencia_codigo` | `codigo_barras` con índice único `(negocio_id, codigo)` que incluye ítems eliminados |
| Inventario | `lote`, `saldo`, `producto_costo`, `documento`, `documento_linea`, `movimiento_kardex`, `conteo`, `conteo_linea` | `movimiento_kardex` y `documento` son de solo inserción (sección 6.2) |
| Ventas | `venta`, `venta_linea`, `venta_anulacion`, `devolucion`, `devolucion_linea`, `forma_pago` | Cada venta guarda precio, descuento, tarifa de IVA y costo de cada línea |
| Clientes | `cliente` | Identificación única por negocio cuando existe |
| Impuestos | `tarifa_iva` | Porcentaje, fecha de inicio, estado y tarifa de reemplazo |
| Auditoría | `registro_accion`, `registro_ingreso`, `registro_admin`, `acceso_soporte` | Solo inserción |
| Soporte técnico | `correo_pendiente` (bandeja de salida), `carga_excel`, `exportacion`, `shedlock` | |

### 5.3 Restricciones que la base debe hacer cumplir

Lo siguiente no depende de que el código sea correcto:

- Saldo nunca negativo: `CHECK (cantidad >= 0)` en `saldo`.
- RUC único: índice único sobre `negocio.ruc`; correo único: índice único sobre `lower(cuenta.correo)`.
- Un solo documento por operación: índice único `(negocio_id, operacion_id)` en `documento`.
- Un solo dueño mínimo: se valida dentro de la transacción que cambia roles, bloqueando las filas de membresía del negocio.
- Códigos de barras únicos por negocio, productos con stock inicial único por producto, local y lote.
- Aislamiento por negocio con seguridad por fila (sección 7.3).

## 6. Kárdex, stock y costos

Esta es la parte de mayor riesgo del sistema. Se escribe con SQL explícito, se prueba con concurrencia real y se revisa con especial cuidado.

### 6.1 Idempotencia (decisión 8, RF-44)

Todo documento que cambia stock o dinero (venta, entrada, baja, transferencia, conteo, devolución, anulación) recibe un `operacion_id` UUID generado en el dispositivo.

1. La primera sentencia de la transacción inserta el documento con `ON CONFLICT (negocio_id, operacion_id) DO NOTHING`.
2. Si el insert no devuelve fila, otra petición ya lo creó (o lo está creando): se espera su resultado y se devuelve el documento original con el mismo código HTTP, sin repetir efectos.
3. Si dos reintentos llegan a la vez, el índice único obliga a esperar al primero, y el segundo recibe el resultado ya confirmado.

### 6.2 Inalterabilidad (regla 1, decisión 6)

- El rol de la aplicación solo tiene `INSERT` y `SELECT` sobre `documento`, `documento_linea` y `movimiento_kardex`, y ningún `UPDATE` ni `DELETE`.
- Un disparador adicional rechaza cualquier `UPDATE` o `DELETE` sobre esas tablas, incluso del propietario.
- Un error se corrige con un movimiento nuevo cuyo campo `revierte_id` apunta al movimiento original.
- Los estados que cambian (por ejemplo «anulada») viven en tablas separadas (`venta_anulacion`) y no en el documento.

### 6.3 Costo promedio (regla 2, regla 15, regla 26, decisión 4)

`producto_costo` guarda, por producto: `cantidad_costeada`, `costo_promedio` (nulo si «no disponible») y el valor acumulado. Se actualiza en la misma transacción del movimiento, bloqueando su fila (`SELECT ... FOR UPDATE`), lo que serializa las entradas del mismo producto.

| Movimiento | Efecto sobre el costo promedio | Valor del movimiento |
| --- | --- | --- |
| Entrada con costo | Recalcula: `(cc × promedio + q × costo) / (cc + q)` | `q × costo` |
| Entrada sin costo | No cambia el promedio ni `cantidad_costeada` | sin valor |
| Ajuste de costo | Recalcula solo hacia adelante, sobre las unidades de esa entrada que siguen en stock | sin cantidad |
| Venta, baja, transferencia enviada, faltante de conteo | No cambia el promedio | `q × promedio vigente` |
| Anulación o devolución de cliente al stock | No cambia el promedio | costo congelado de la venta original (regla 26) |
| Devolución a proveedor | No cambia el promedio | `q × promedio vigente` |
| Transferencia | El promedio es del negocio; no cambia | el mismo valor en ambos lados |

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

Una transferencia es un documento con dos movimientos vinculados, la salida del origen y la entrada al destino, por el mismo lote y la misma caducidad, guardados en una transacción. Con presentaciones se convierte a unidad base antes.

## 7. Seguridad

### 7.1 Autenticación y sesiones

- Contraseñas con **Argon2id** (parámetros de la guía OWASP vigente); nunca se guardan ni se registran en claro.
- Sesión **opaca**: un token aleatorio de 256 bits cuyo hash SHA-256 se guarda en la tabla `sesion` con cuenta, tipo (negocio o administrador), dispositivo, IP, creación, último uso y revocación. Esto permite el cierre remoto «al instante» (RF-09, RF-10) y la caducidad de 30 días sin uso (RF-52). Cada petición valida la sesión con una consulta indexada; el último uso se actualiza como máximo una vez por hora para no escribir en cada petición.
- Se recomienda entregar el token en una **cookie HttpOnly, Secure y SameSite**, con protección contra CSRF mediante un encabezado personalizado obligatorio y CORS restringido a los dominios propios. Si el cliente final exige otra cosa (por ejemplo, un encabezado `Authorization`), se decide con la PWA.
- El administrador usa un dominio, una cookie y una tabla de cuentas independientes; su inicio exige contraseña más un código TOTP (RF-59). Los códigos de recuperación y el secreto TOTP se guardan cifrados.
- Limitación de tasa (Bucket4j o equivalente) en inicio de sesión, recuperación y cambio de contraseña, además del bloqueo por cuenta de RF-51.

### 7.2 Autorización

- Los permisos viven como constantes en el código (el catálogo solo cambia con una nueva versión de la app) y se siembran en la tabla `permiso`.
- Cada caso de uso declara el permiso que exige con una anotación (`@RequierePermiso(VENTAS_ANULAR)`) evaluada por un componente central.
- Además del permiso, se valida el **alcance de local**: el empleado solo opera en sus locales asignados.
- Los permisos efectivos se resuelven en cada petición con una versión del rol (`rol.version`); así un cambio de rol rige desde la siguiente acción del empleado sin esperar al vencimiento de una caché.
- Los permisos reservados al dueño (equipo, roles, dueños, soporte, registros, configuración, descarga y baja) están marcados como tales y el servicio de roles impide asignarlos a otro rol.
- Pruebas automáticas recorren la matriz de permisos por rol y por endpoint, y buscan elevación de privilegios (RNF-12).

### 7.3 Aislamiento entre negocios (decisión 13, RNF-06)

1. Todas las tablas de negocio tienen `negocio_id` y una política de seguridad por fila: `USING (negocio_id = current_setting('app.negocio_id')::bigint)`, con `FORCE ROW LEVEL SECURITY`.
2. La aplicación se conecta con el rol `app_negocio`, que **no es propietario** de las tablas y no tiene `BYPASSRLS`. Las migraciones corren con otro rol (`migraciones`).
3. Al inicio de **cada transacción** se ejecuta `SELECT set_config('app.negocio_id', :id, true)` (alcance local de la transacción), de modo que el valor no se filtra entre peticiones que reutilizan una conexión del pool. Todo acceso a datos de negocio debe ocurrir dentro de una transacción; una consulta sin contexto devuelve cero filas.
4. Una prueba de integración con dos negocios intenta cada endpoint con datos del otro negocio y debe obtener «no encontrado».
5. Los identificadores secuenciales (decisión 15) se pueden adivinar, por lo que la protección real es la seguridad por fila y la validación de permisos, no la opacidad del identificador.

### 7.4 Panel del administrador

El rol `app_plataforma` tiene acceso completo, como se aceptó en la decisión 14. Para limitar el riesgo: el código del panel solo consulta datos de un negocio a través de un servicio que exige un acceso de soporte vigente (BE-24) y lo registra; las consultas son de solo lectura; el panel no comparte pool de conexiones con la API de negocios; y existe una prueba que falla si un controlador del panel usa un repositorio de negocio sin pasar por ese servicio.

### 7.5 Registros inalterables

`registro_accion` (por negocio), `registro_ingreso` y `registro_admin` son de solo inserción, con las mismas protecciones que el kárdex. El registro del administrador incluye las altas, suspensiones, reactivaciones, bajas, restablecimientos, cambios de tarifas, planes y catálogos, y cada acceso de soporte (RF-59). Los datos personales no se copian a los registros más de lo necesario (RNF-09).

### 7.6 Otros controles

- TLS en todo el tránsito; cifrado en reposo de la base y del almacenamiento de objetos (RNF-05).
- Secretos solo por variables de entorno o un gestor de secretos; nada en el repositorio.
- Cabeceras de seguridad, tamaño máximo de petición y de archivo, y validación del tipo real de los archivos subidos (fotos y Excel).
- Dependencias revisadas en la integración continua (OWASP Dependency-Check o similar).
- Los mensajes de error no revelan si un correo existe en la recuperación de acceso.

## 8. Reglas de dominio en código

### 8.1 Validadores ecuatorianos

- **RUC:** 13 dígitos, provincia (01 a 24 o 30), terminación `001` y dígito verificador según el tercer dígito (persona natural con el algoritmo de la cédula, módulo 10; sociedad privada, módulo 11; entidad pública, módulo 11 con sus propios coeficientes). Se escribe como una clase de dominio con **vectores de prueba reales** del SRI y casos límite; los coeficientes exactos se verifican contra la documentación oficial antes de implementar.
- **Cédula:** 10 dígitos, provincia válida y dígito verificador de módulo 10. En clientes se usa para validar cuando el tipo es cédula o RUC; el pasaporte no se valida.
- **Contraseñas comunes:** lista empaquetada y comparación sin distinguir mayúsculas.

### 8.2 IVA y precios (regla 12, regla 23)

- `tarifa_iva` con porcentaje, fecha de inicio y estado; la tarifa vigente de un producto se resuelve a la fecha de la venta en la zona de Ecuador.
- Línea de venta: `base = precio_sin_iva × cantidad − descuento`; `iva = round(base × tarifa, 2)` por línea; el total es la suma de líneas ya redondeadas.
- La utilidad de la línea es `base − costo congelado`, o «no disponible» si no hay costo.
- El cálculo se implementa como una función pura, con pruebas de propiedades (por ejemplo, el total siempre es la suma de líneas) y pruebas de casos de redondeo. El documento general indica que un contador debe validarlo por régimen.

### 8.3 Tiempo (decisiones 11 y 12)

- La JVM y la sesión de la base trabajan en UTC. Un `Clock` inyectado reemplaza a `Instant.now()` para poder probar.
- «Hoy» y los cortes del panel se calculan con `America/Guayaquil`. Un producto vence al terminar el día de su fecha de caducidad en esa zona.
- El API devuelve instantes en formato ISO-8601 con `Z`; la conversión a hora local la hace el cliente.

## 9. Procesos en segundo plano

### 9.1 Bandeja de salida de correo

Los correos (enlaces de recuperación, avisos de bloqueo, cambios de dueño o de correo, avisos de IVA reemplazado, avisos a dueños) se insertan en `correo_pendiente` dentro de la misma transacción que los origina y un proceso los envía con reintentos y retroceso exponencial. Así no se pierde un aviso si el proveedor falla, ni se envía uno de una transacción que se revirtió. Nunca se envían contraseñas temporales por este medio (RF-60).

### 9.2 Revisión nocturna de saldos (decisión 1)

Compara, por negocio, `saldo` con la suma del kárdex y registra cualquier diferencia como métrica y alerta. No corrige sola: una diferencia es un defecto que se investiga.

### 9.3 Descarga de información del negocio (RF-45)

Una exportación se solicita y se genera de forma asíncrona (CSV por entidad más un archivo con los datos de la ficha), se comprime y se guarda con un enlace prefirmado de vigencia corta. Solo los dueños pueden pedirla y queda en el registro de acciones. La baja del negocio la solicita el dueño (`solicitud_baja`) y la ejecuta el administrador; un negocio dado de baja no permite ingresar, por lo que los dueños deben descargar antes.

### 9.4 Limpieza

Sesiones vencidas y revocadas antiguas, tokens de recuperación usados o vencidos, y exportaciones y cargas viejas se depuran periódicamente. El kárdex y los registros inalterables nunca se depuran.

## 10. Convenciones de la API

- **Versionado** por ruta (`/api/v1`). Un cambio incompatible exige una versión nueva.
- **Errores** en `application/problem+json` (RFC 9457) con un `code` estable (por ejemplo `STOCK_INSUFICIENTE`, `PERMISO_DENEGADO`, `NEGOCIO_SUSPENDIDO`, `RUC_INVALIDO`, `CODIGO_DUPLICADO`, `CAMBIO_CONTRASENA_REQUERIDO`) y un mensaje en español en lenguaje cotidiano (RNF-01). El cliente decide su comportamiento por el `code`, no por el texto.
- **Idempotencia:** los documentos llevan `operacion_id` en el cuerpo; un reintento devuelve el resultado original.
- **Paginación** por cursor (kárdex, ventas, registros), con límite máximo por página.
- **Dinero y cantidades** como cadenas decimales en JSON (`"12.50"`) para no perder exactitud; nunca como números de coma flotante.
- **Filtrado por permisos** en la respuesta: sin permiso de costos, los campos de costo, utilidad y valor de inventario no se envían.
- **Contrato:** OpenAPI generado y versionado en el repositorio; las pruebas de contrato fallan si el contrato cambia sin querer. De él se generan los clientes tipados de la PWA y del panel.
- **Compresión, caché condicional (ETag) y respuestas ligeras** para redes lentas (RNF-02, RNF-11): las listas devuelven solo los campos necesarios, y el catálogo admite sincronización incremental por fecha de modificación.
- **Subida de fotos:** el cliente las comprime y las sube a una URL prefirmada; el backend valida tipo y tamaño y guarda solo la referencia.

## 11. Requerimientos no funcionales aplicados al backend

| RNF | Qué debe cumplir el backend | Cómo se verifica |
| --- | --- | --- |
| RNF-02, 03 | Respuestas en menos de 500 ms en el percentil 95 para las rutas de venta y consulta con 2.000 productos y 50.000 movimientos; las pantallas completas en menos de 2 s | Pruebas de carga con k6 o Gatling sobre datos sintéticos |
| RNF-05 | TLS, cifrado en reposo, contraseñas con Argon2id, sesiones revocables | Revisión de seguridad antes del lanzamiento |
| RNF-06 | Seguridad por fila con pruebas cruzadas entre dos negocios | Pruebas automáticas en cada integración continua |
| RNF-07 | Respaldo continuo (archivado de WAL con recuperación a un punto en el tiempo) con pérdida máxima de 1 hora | Simulacro de restauración trimestral |
| RNF-08 | 99,5 % mensual; comprobaciones de salud y de preparación; migraciones sin tiempo de inactividad cuando sea posible | Monitoreo continuo y alertas |
| RNF-09 | Recoger solo los datos necesarios; registrar quién accede a datos personales; procedimiento de notificación en 5 días | Revisión legal |
| RNF-12 | Autorización siempre en el servidor | Pruebas de permisos por rol y por endpoint |

## 12. Calidad y pruebas

- **Pirámide:** muchas pruebas unitarias del dominio (kárdex, costo, IVA, validadores), pruebas de integración con PostgreSQL real vía Testcontainers para cada caso de uso, y pocas pruebas de extremo a extremo sobre los flujos críticos.
- **Concurrencia (obligatoria):** 50 ventas simultáneas del mismo producto con stock para 10 deben dejar exactamente 10 vendidas y 40 rechazadas, saldo cero y kárdex coherente; el mismo `operacion_id` enviado 10 veces en paralelo crea un solo documento.
- **Propiedades del kárdex:** tras cualquier secuencia aleatoria de operaciones válidas, el `saldo` coincide con la suma del kárdex, nunca es negativo y el valor total del inventario coincide con la suma de sus movimientos (con jqwik o similar).
- **Seguridad:** acceso cruzado entre negocios, matriz de permisos, intentos de elevación, bloqueo de cuenta, caducidad y revocación de sesiones.
- **Arquitectura:** ArchUnit y Spring Modulith comprueban los límites de módulos y que ningún controlador use repositorios de otro módulo.
- **Migraciones:** una prueba aplica todas las migraciones sobre una base vacía y comprueba que el rol de la aplicación no pueda hacer `UPDATE` ni `DELETE` sobre el kárdex.
- **Integración continua** (por ejemplo GitHub Actions): compilar, pruebas, análisis estático, revisión de dependencias y cobertura. La rama principal solo acepta cambios con la integración en verde.
- **Datos de prueba:** un generador de negocios sintéticos (2.000 productos y 50.000 movimientos) para las pruebas de rendimiento.

## 13. Estructura del proyecto y entorno local

```text
backend/
  pom.xml
  docker-compose.yml          # PostgreSQL, almacenamiento de objetos local y correo de pruebas
  src/main/java/ec/stockapp/
    compartido/  identidad/  acceso/  negocio/  catalogo/  cargaexcel/
    inventario/  ventas/  clientes/  impuestos/  plataforma/  auditoria/
  src/main/resources/
    db/migration/             # Flyway: V001__..., con RLS, roles y disparadores
    messages_es.properties
  src/test/java/...           # unitarias, integración y arquitectura
```

El entorno local se levanta con `docker compose up` y un comando para ejecutar la aplicación; un perfil `dev` precarga un negocio de ejemplo. La configuración de producción se inyecta solo por variables de entorno.

## 14. Preparado para la fase 2 y fuera del MVP

El modelo debe admitir estos cambios sin migraciones destructivas, pero no se construyen en el MVP:

| Fase 2 | Cómo lo prepara el MVP |
| --- | --- |
| Varios negocios por cuenta (RF-76) | `cuenta` y `membresia` ya están separadas; solo se levanta la restricción |
| Planes de pago y límites (RF-72) | `negocio` ya tiene plan y estado; los límites se leen de la tabla de planes |
| Facturación electrónica (RF-63) | `venta` guarda la tarifa de IVA y la identificación del cliente; se agregará un módulo `facturacion` con el proveedor |
| Ventas a crédito (RF-65) | `venta` y `cliente` están separados del cobro; se agrega un módulo de cuentas por cobrar |
| Proveedores y compras (RF-67) | El proveedor de las entradas es hoy texto libre; pasa a una entidad con migración de datos |
| Caja y pago dividido (RF-68) | La forma de pago es un campo de la venta; pasa a una tabla de pagos por venta |
| Recuperación del dueño por correo (RF-77) | Se reutiliza el enlace de recuperación de BE-07 |
| Alertas por correo (RF-75) | La bandeja de salida ya existe |
| Variantes (decisión pendiente) | Un campo opcional `producto_padre_id` se agregaría sin tocar el kárdex |

Fuera del backend en todas las fases por ahora: uso sin conexión (el documento general lo excluye).

## 15. Hitos de construcción sugeridos

Cada hito termina con pruebas en verde y se puede demostrar con la API.

1. **Cimientos.** Proyecto, integración continua, Testcontainers, Flyway, roles de base, seguridad por fila y su prueba de acceso cruzado, modelo de errores, reloj, dinero y cantidades.
2. **Identidad y acceso.** Cuentas, sesiones, bloqueo, recuperación, roles, permisos, equipo y registros de ingresos.
3. **Plataforma.** Administradores con 2FA, alta de negocios (con validación de RUC), tarifas, catálogos, soporte y registro del administrador.
4. **Catálogo.** Productos, categorías, unidades, presentaciones, códigos y búsqueda.
5. **Inventario.** Kárdex, saldos, costo promedio, lotes, entradas, bajas, transferencias y la revisión nocturna, con las pruebas de concurrencia y de propiedades.
6. **Ventas.** Venta con IVA y descuentos, devoluciones, anulaciones, historial y panel.
7. **Clientes, conteos y alertas.**
8. **Carga con Excel y descarga de información.**
9. **Endurecimiento.** Revisión de seguridad, pruebas de carga, simulacro de restauración y observabilidad.

El hito 1 se debe cerrar antes de escribir cualquier módulo de negocio, porque el aislamiento y el kárdex son difíciles de corregir una vez que hay datos.

## 16. Decisiones técnicas pendientes

- [ ] ¿Dónde se despliega (proveedor de nube) y con qué base administrada? Tiene que ofrecer respaldo continuo con recuperación a un punto en el tiempo (RNF-07) y una región cercana a Ecuador.
- [ ] ¿Qué proveedor de correo transaccional y de almacenamiento de objetos se usará?
- [ ] ¿Sesión por cookie o por encabezado `Authorization`? Se decide al definir el documento de la PWA; la recomendación es la cookie HttpOnly.
- [ ] ¿El número de venta es consecutivo por negocio o basta el identificador secuencial de la plataforma? Un consecutivo por negocio es más natural para el dueño pero añade un contador que serializa las ventas del negocio.
- [ ] **Precisión del costo promedio.** La regla 28 fija 2 decimales, pero un promedio calculado y almacenado con 2 decimales acumula error. Se propone guardar el promedio internamente con 6 decimales (sin mostrarlo) y redondear a 2 decimales solo el valor de cada movimiento; requiere confirmar que no contradice la regla 28.
- [ ] **Costo promedio con entradas sin costo.** El modelo de `cantidad_costeada` (sección 6.3) debe validarse con casos reales (entrada sin costo, venta, ajuste de costo posterior) antes de implementarlo; conviene definir con un contador el valor de la utilidad en esos casos.
- [ ] ¿Una instancia o dos (perfiles `negocios` y `plataforma`) al lanzar? Una basta para el piloto; dos mejora el aislamiento.
- [ ] ¿Versión exacta de Java y de Spring Boot al iniciar? Se fija al crear el proyecto con las versiones estables vigentes.
- [ ] ¿Paquete raíz y nombre del artefacto?
- [ ] ¿Se usa una herramienta de gestión de secretos del proveedor o variables de entorno cifradas?
