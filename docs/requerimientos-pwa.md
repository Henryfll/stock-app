# Requerimientos de la PWA: app de control de inventarios

29 de diciembre de 2026 · Henry Llamuca

Este documento deriva de [requerimientos-app-inventarios.md](requerimientos-app-inventarios.md), que es la fuente de verdad del producto, y se apoya en [requerimientos-backend.md](requerimientos-backend.md), cuyo contrato de API consume. Aquí se traduce lo definido a lo que debe construir la aplicación que usan los dueños y empleados: stack, arquitectura, pantallas, escaneo, estado, seguridad, rendimiento y calidad. Los identificadores RF, RNF, reglas y BE remiten a esos documentos; si allí se renumera, este se actualiza.

El tercer documento de la serie (el panel del administrador de la plataforma) es otra aplicación, con su propio dominio y sus propias sesiones.

## 1. Alcance de la PWA

La PWA es la aplicación que usan **dueños y empleados** para operar un negocio: vender, mover stock, administrar productos, clientes y equipo. Es:

- **100 % en línea.** No hay modo sin conexión ni venta diferida (documento general, «Fuera del alcance»). La app avisa con claridad cuándo no hay conexión y no pierde lo digitado.
- **Mobile first,** instalable, pensada para un Android de gama baja con Chrome (RNF-04). Funciona también en computadora, donde se hace la carga inicial con Excel (RF-21). iPhone con Safari se atiende según la demanda. **Navegadores soportados en el MVP:** las dos últimas versiones de Chrome en Android y de Chrome, Edge y Firefox en computadora.
- **Solo presentación y captura.** Ningún cálculo ni permiso de la interfaz es la autoridad: el servidor valida todo (RNF-12). La interfaz oculta lo que el usuario no puede hacer y muestra un cálculo de vista previa, pero acepta siempre la respuesta del servidor.
- **Una sola app para todos los roles.** Lo que cada persona ve depende de los permisos de su rol y de sus locales, que el servidor le entrega.

Fuera del alcance del MVP: modo oscuro (un solo tema claro), venta sin conexión, notificaciones push (sin push, decisión del documento general), aplicación nativa, impresión de etiquetas (RF-69), comprobantes por WhatsApp (RF-64), reportes y exportaciones (RF-66), caja (RF-68), ventas a crédito (RF-65) y la optimización de escritorio de la fase 2 (RF-71).

## 2. Stack tecnológico

| Capa | Elección | Motivo |
| --- | --- | --- |
| Framework | Angular (última versión estable al iniciar), componentes independientes (`standalone`), señales (`signal`) y detección de cambios sin zona (`zoneless`) | Estructura completa y conocida para un equipo con experiencia en Java; las señales y la ausencia de zona reducen trabajo en gama baja |
| Lenguaje | TypeScript en modo estricto | Evita errores de tipos con dinero y cantidades |
| Compilación | Angular CLI con el constructor `esbuild`, rutas con carga diferida y `@defer` | Paquete inicial pequeño; el escáner y la carga de Excel se descargan solo al usarse |
| Interfaz | Angular Material con CDK y un tema propio (decisión tomada) | Accesible por defecto; el CDK trae desplazamiento virtual, diálogos y foco |
| Estilos | SCSS con variables de diseño (colores, espacios, tamaño táctil mínimo de 48 px) | RNF-10 |
| Formularios | Formularios reactivos tipados | Validación clara y mensajes en español |
| Estado | Servicios con señales por funcionalidad; NgRx SignalStore solo donde haya estado compartido complejo (la venta en curso) | Sin una librería global pesada |
| HTTP | `HttpClient` con interceptores (CSRF, correlación, errores) | Un solo lugar para el manejo transversal |
| Cliente de API | Generado desde los OpenAPI de los servicios del backend (por ejemplo con `ng-openapi-gen` u OpenAPI Generator) | Los tipos del contrato se comparten sin escribirlos a mano; los cambios incompatibles rompen la compilación |
| Dinero y cantidades | `decimal.js` (o `big.js`) envuelto en un tipo propio `Dinero` y `Cantidad` | Nunca `number` para dinero; el API envía cadenas decimales |
| PWA | `@angular/service-worker`, manifiesto web | Instalación y actualización controladas; sin caché de datos |
| Escaneo | API nativa `BarcodeDetector` en Chrome Android, con `@zxing/browser` como alternativa cargada bajo demanda | Rápido donde se puede, funcional donde no (iPhone) |
| Fotos | Compresión en el navegador con `canvas` antes de subir | RNF-11 |
| Idioma | Solo español de Ecuador (`es-EC`), textos centralizados | Un mensaje en un solo lugar; cambiar de idioma no está en el MVP |
| Pruebas | Vitest con Testing Library, Playwright para extremo a extremo y axe para accesibilidad (Karma está en desuso) | Ver sección 12 |
| Calidad | ESLint, Prettier y presupuestos de tamaño en la integración continua | Evitar que el paquete crezca sin control |

## 3. Arquitectura de la aplicación

### 3.1 Estructura

La PWA vive en un espacio de trabajo de Angular compartido con el panel del administrador: `projects/pwa` y `projects/admin` son dos aplicaciones, y `projects/ui` (tema y componentes) y `projects/api-client` (cliente generado) son bibliotecas comunes. Se compilan y despliegan por separado. La estructura siguiente es la de `projects/pwa`.

```text
pwa/
  angular.json
  src/app/
    nucleo/            # sesión, usuario actual y permisos, local activo, interceptores,
                       # reloj, manejo de errores, conexión, actualización de la app
    compartido/        # componentes de interfaz, pipes de dinero y fecha, directivas
    api/               # cliente generado desde los OpenAPI (no se edita a mano)
    funciones/
      acceso/          # ingreso, primer ingreso, recuperación, contraseña, términos
      panel/
      venta/           # venta nueva, escaneo, cobro
      ventas/          # historial, detalle, devolución, anulación
      productos/       # lista, ficha, presentaciones, códigos, duplicar, carga con Excel
      stock/           # entradas, bajas, transferencias, kárdex, conteos, lotes, alertas
      clientes/
      equipo/          # empleados, roles, dueños, sesiones, ingresos
      configuracion/   # negocio, descarga de datos, baja, acciones
      perfil/
  src/ngsw-config.json
  src/manifest.webmanifest
```

Cada carpeta de `funciones` se carga de forma diferida por ruta. Una función no importa archivos de otra; lo compartido va en `nucleo` o `compartido`. Una regla de ESLint o una prueba de arquitectura lo hace cumplir.

### 3.2 Relación con el backend

- La PWA habla **solo con el gateway** (`/api/v1/**`), nunca con un servicio directo.
- La PWA no sabe cuántos servicios hay: el cliente generado se agrupa por funcionalidad, no por servicio.
- Cada pantalla se resuelve con las llamadas a un servicio, como pide el backend (sección 10 del documento del backend).
- Toda operación que cambia stock o dinero lleva un `operacion_id` (UUID) generado en el dispositivo con `crypto.randomUUID()` (sección 6.4).

### 3.3 Sesión y seguridad del cliente

- **Cookie HttpOnly, Secure y SameSite** emitida por el gateway; el JavaScript nunca ve el token. Es una decisión tomada, compartida con el documento del backend.
- El interceptor envía las credenciales (`withCredentials`) y el encabezado personalizado anti-CSRF que exige el gateway.
- La app y el API comparten el mismo sitio (por ejemplo `app.…` y `api.…` bajo un mismo dominio registrable) para que la cookie sea de mismo sitio.
- Una respuesta de sesión vencida o revocada (401) lleva a la pantalla de ingreso conservando el borrador de lo que se estaba haciendo (sección 6.5).
- No se guarda ningún token, contraseña ni dato personal en `localStorage`, `IndexedDB` ni en la caché del service worker.

## 4. Requerimientos funcionales de la PWA

La columna «RF/BE» indica de dónde sale cada uno. «Permiso» es el permiso de rol que la interfaz comprueba para mostrar la opción; el servidor lo vuelve a validar.

### 4.1 Acceso y primer ingreso

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| FE-01 | Pantalla de ingreso con correo y contraseña | RF-46, BE-01 | Mensajes de error genéricos; muestra el bloqueo temporal con el tiempo restante (RF-51) |
| FE-02 | Flujo obligatorio del primer ingreso: cambiar la contraseña temporal y aceptar los términos y la política de privacidad | RF-46, BE-02 | Mientras esté pendiente, solo se puede ver este flujo; el dueño además acepta el aviso de que el registro de ventas no reemplaza la factura (RF-37) |
| FE-03 | Recuperar el acceso con un enlace al correo y fijar la nueva contraseña desde él | RF-47, 54, BE-07 | El enlace vale 1 hora y se usa una vez; la pantalla explica los otros caminos (pedirla al dueño o contactar a soporte) |
| FE-04 | Medidor y reglas visibles de contraseña segura | RF-49 | Mínimo 8 caracteres; el servidor decide si es una de las comunes |
| FE-05 | Cambiar la propia contraseña, pidiendo la actual | RF-50 | Avisa que se cerrarán las demás sesiones |
| FE-06 | Ver los dispositivos con sesión activa y cerrar cualquiera | RF-52, BE-05 | Marca el dispositivo actual |
| FE-07 | Cerrar sesión | RF-52 | Borra el borrador local y el estado en memoria |
| FE-08 | Mostrar el mensaje de negocio suspendido o dado de baja, con los datos de contacto, y no dejar usar la app | RF-48, BE-16 | Pantalla de bloqueo que reemplaza toda la navegación |

### 4.2 Estructura de la app y usuario actual

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| FE-10 | Cargar al entrar el contexto del usuario: rol, permisos, locales, estado del negocio y si es un negocio de una sola persona | RF-05, 08, BE-15 | Un servicio de usuario actual con señales; todo el resto de la app lo consulta |
| FE-11 | Mostrar u ocultar menús y acciones según los permisos | RNF-12 | Una directiva `*puede="'PERMISO'"` y guardas de ruta; ocultar no sustituye la validación del servidor |
| FE-12 | Elegir y mostrar siempre el local activo; se elige solo si el usuario tiene uno | RF-13 | Visible en el encabezado; se recuerda por dispositivo y negocio (solo el identificador del local) |
| FE-13 | Modo individual: sin menús de equipo y roles mientras el dueño no agregue empleados | RF-08 | Los menús aparecen al agregar el primer empleado; las aprobaciones se omiten cuando la misma persona hace y aprueba |
| FE-14 | Recorrido guiado de tres pasos (agregar un producto, registrar una venta, ver el stock) | RF-42, BE-33 | Se puede saltar y volver a abrir; ligero, sin librería externa; no crea datos |
| FE-15 | Sugerencias del primer uso: categorías típicas del tipo de negocio para aceptar, editar o descartar | RF-41 | No crea productos ni stock |
| FE-16 | Navegación inferior en el celular y lateral en la computadora | RF-21, RNF-04 | Mismo contenido, distinto diseño |
| FE-17 | Avisos globales: sin conexión, servicio no disponible y nueva versión de la app | RNF-02 | Ver secciones 6.3 y 8.2 |

### 4.3 Venta

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| FE-20 | Pantalla de nueva venta con acceso rápido desde el panel y desde la navegación | RF-31, 34 | Una venta de un producto en 3 toques o menos |
| FE-21 | Agregar productos buscando por nombre o código, escaneando con la cámara o con un lector externo | RF-22, 23 | Sección 5 |
| FE-22 | Editar cantidad (con decimales, teclado numérico), presentación, descuento (en porcentaje o monto) y lote de cada línea | RF-17, 31, 16 | `inputmode="decimal"`; el lote se propone según vencimiento y se puede cambiar (regla 17) |
| FE-23 | Mostrar precio sin IVA, IVA y total de cada línea y de la venta como vista previa | RF-14, regla 12 | El servidor decide; si difiere, se muestra el del servidor |
| FE-24 | Elegir cliente de forma opcional y una forma de pago del catálogo | RF-31, 36, 61 | Sin cliente, la venta es anónima; la forma de pago es una sola por venta |
| FE-25 | Avisar cuando el precio queda bajo el costo y pedir confirmación | regla 6, BE-73 | Solo quien ve costos; el servidor informa la advertencia y el cliente confirma |
| FE-26 | Mostrar el stock insuficiente de cada línea afectada sin perder la venta en curso | RF-31, regla 4, 8 | Marca la línea y ofrece ajustar la cantidad |
| FE-27 | Confirmar de forma idempotente, mostrar el resultado y ofrecer «Nueva venta» | RF-44, BE-83 | Sección 6.4 |
| FE-28 | Conservar la venta en curso si se cae la conexión o se cierra la sesión | RF-44 | Sección 6.5 |

### 4.4 Historial, devoluciones y anulaciones

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| FE-30 | Historial de ventas con filtros por fecha, local, vendedor, producto y categoría | RF-35, 15 | Sin el permiso de ver todas, solo las propias; paginación por cursor |
| FE-31 | Detalle de una venta con el aviso de que no reemplaza la factura ni la nota de venta | RF-35, 37, BE-78 | Muestra «anulada» cuando corresponde |
| FE-32 | Anular una venta desde el detalle | RF-33, BE-75 | Permiso de anular; confirmación explícita; muestra el documento de anulación |
| FE-33 | Registrar devoluciones de clientes, decidiendo si vuelven al stock y pidiendo el motivo si no vuelven | RF-32, BE-74 | Permiso de devoluciones |
| FE-34 | Registrar devoluciones a proveedores con proveedor opcional en texto libre | RF-32 | |

### 4.5 Productos y catálogo

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| FE-40 | Lista de productos con búsqueda, filtro por categoría y vista rápida de stock | RF-14, 15, 22 | Desplazamiento virtual; respuesta en menos de 1 segundo |
| FE-41 | Formulario de producto: nombre y precio sin IVA obligatorios; tarifa de IVA (la habitual por defecto), costo, categoría, foto, unidad, código | RF-14, 16, 18 | El precio final se muestra junto al precio sin IVA; el campo de costo no aparece sin el permiso de ver costos |
| FE-42 | Crear categorías, unidades propias y presentaciones al momento de usarlas | RF-15, 16, 17 | Sin salir del formulario del producto |
| FE-43 | Administrar los códigos de barras del producto y de sus presentaciones | RF-18 | El principal y los adicionales; muestra el interno generado (`P000123`) |
| FE-44 | Duplicar un producto con el nombre editable antes de guardar | RF-19, BE-46 | Para crear «Camiseta M roja» desde «Camiseta S roja» |
| FE-45 | Eliminar un producto con la explicación del bloqueo si tiene stock | RF-14, regla 7 | Indica cómo dejarlo en cero (baja, transferencia o conteo) |
| FE-46 | Tomar o elegir una foto y comprimirla antes de subirla | RF-14, RNF-11 | Sección 8.3 |
| FE-47 | Valores iniciales según el tipo de negocio (control de lotes, unidades y presentaciones sugeridas) | RF-40 | Editables por producto |
| FE-48 | Carga inicial con Excel: descargar la plantilla, subir el archivo, ver los errores por fila y confirmar | RF-20, 21, BE-50 a 53 | Pensada para computadora; muestra «ya cargado» y las categorías creadas |

### 4.6 Stock

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| FE-50 | Registrar entradas de mercadería con local, producto o presentación, cantidad, costo, lote y caducidad | RF-24, BE-60 | Sin permiso de costos no se muestra ni se digita el costo; el lote y la caducidad solo aparecen en productos que los usan |
| FE-51 | Completar el costo faltante de una entrada desde el kárdex, donde las entradas pendientes aparecen marcadas «sin costo» | RF-25, BE-61 | Solo con el permiso de ver costos y utilidad; la app no avisa ni lista las pendientes fuera del kárdex |
| FE-52 | Registrar bajas con motivo obligatorio | RF-26, BE-62 | Daño, caducidad, robo o consumo propio |
| FE-53 | Transferir productos entre locales | RF-02, BE-63 | Muestra la salida y la entrada; el total del negocio no cambia |
| FE-54 | Consultar el kárdex de un producto, por local y lote, con un filtro para ver las entradas sin costo | RF-27, BE-64 | Sin permiso de costos, sin columnas de costo ni valor (y sin la marca ni el filtro de «sin costo») |
| FE-55 | Hacer conteos físicos totales o por categoría, comparar con lo registrado y ajustar | RF-29, BE-66 | Escaneo para sumar lo contado; aprobación solo para quien tenga el permiso, con una confirmación si coincide con quien contó |
| FE-56 | Definir el stock mínimo por local y ver la lista de reposición | RF-28, BE-65 | |
| FE-57 | Ver lo vencido y lo próximo a vencer por local, con el plazo de aviso configurable | RF-30, BE-67 | Un lote sin fecha nunca aparece como vencido |
| FE-58 | Centro de avisos dentro de la app con el contador de stock bajo y por vencer | RF-28, 30 | Se actualiza al abrir la app y al volver a ella; no hay notificaciones push |

### 4.7 Panel y clientes

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| FE-60 | Panel con ventas, utilidad, stock bajo y valor del inventario, por local y fecha | RF-34, BE-77 | Sin permiso de ver todas las ventas, solo las propias del día; sin permiso de costos, sin utilidad ni valor del inventario |
| FE-61 | CRUD de clientes con búsqueda por nombre o identificación y ficha con su historial | RF-36, BE-79 | Solo el nombre es obligatorio; desactivar es un permiso aparte |

### 4.8 Equipo y configuración (dueño)

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| FE-70 | Lista del equipo con estado y locales; registrar empleados con contraseña temporal, rol y locales | RF-03, 04, BE-10, 11 | La contraseña temporal se muestra una sola vez para entregarla en persona |
| FE-71 | Cambiar el rol o los locales de un empleado, desactivarlo y cerrar sus sesiones | RF-06, 09, 10 | |
| FE-72 | Restablecer la contraseña de un empleado y cambiar su correo | RF-11, 12, BE-14 | Pide confirmar que se verificó su identidad |
| FE-73 | Crear, editar y desactivar roles marcando permisos del catálogo | RF-05, BE-12 | Los permisos reservados al dueño no se pueden marcar; el rol Dueño no se edita |
| FE-74 | Nombrar y quitar dueños | RF-07, BE-13 | No deja quitar al último dueño |
| FE-75 | Ver el registro de ingresos del equipo | RF-53, BE-08 | |
| FE-76 | Ver el registro de acciones con filtros por usuario, local y fecha | RF-43, BE-82 | |
| FE-77 | Administrar locales: crear, editar y desactivar | RF-01, BE-30 | La desactivación explica que el stock debe estar en cero |
| FE-78 | Ver y completar la ficha del negocio; mostrar el RUC, la razón social y el tipo de contribuyente solo de lectura | RF-39, BE-31 | Cambiar el tipo de negocio no modifica productos existentes |
| FE-80 | Descargar la información del negocio y solicitar la baja | RF-45, BE-34 | Explica que tras la baja ya no se puede entrar a descargar los datos |

### 4.9 Plataforma técnica de la PWA

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| FE-90 | Instalar la PWA con un manifiesto completo y una invitación de instalación | RNF-04 | Sección 8.1 |
| FE-91 | Detectar y mostrar el estado de la conexión, y reintentar con calma | RNF-02 | Sección 6.3 |
| FE-92 | Actualizar la app sin perder trabajo y con aviso | RNF-04 | Sección 8.2 |
| FE-93 | Traducir cada código de error del API a un mensaje claro en español | RNF-01, BE | Sección 7 |
| FE-94 | Propagar un identificador de correlación en cada petición | BE-95 | Para seguir un error del cliente hasta el servidor |
| FE-95 | Registrar errores de la app sin datos personales | RNF-09 | Sección 9 |

## 5. Escaneo de códigos de barras (RF-22, RF-23)

- **Cámara:** se abre con `getUserMedia` (exige HTTPS y permiso del usuario). La lectura usa `BarcodeDetector` donde exista (Chrome en Android) y `@zxing/browser` cargado bajo demanda donde no. Formatos: EAN-13, EAN-8, UPC-A, Code 128 y QR.
- **Experiencia:** lectura continua, vibración y sonido al leer, linterna cuando el dispositivo la ofrece, y una pausa corta para no leer el mismo código dos veces seguidas. Escanear otra vez el mismo ítem suma una unidad (RF-23).
- **Sin cámara o sin permiso:** se puede digitar el código; el permiso denegado se explica con los pasos para activarlo.
- **Lector externo USB o Bluetooth:** escribe como un teclado, por lo que no requiere configuración. Un oyente de teclado en las pantallas de venta, entrada, conteo y búsqueda acumula caracteres que llegan con menos de unos 50 ms de diferencia y toma el código al recibir `Enter`; así no se confunde con el teclado normal.
- **Resultado del código:** la app consulta al servidor (BE-45) qué ítem es y qué cantidad base representa (producto o presentación). Si no existe, quien tiene el permiso de crear productos puede crear uno con ese código ya cargado o asociarlo a uno existente; los demás ven «código no encontrado».
- **Cerrar la cámara** al salir de la pantalla y al pasar la app a segundo plano.

## 6. Estado, datos y operaciones

### 6.1 Principio

El servidor es la única fuente de datos. La PWA **no guarda copias persistentes** de datos del negocio (stock, productos, ventas): así todos los dispositivos ven lo mismo (RF-44) y no quedan datos sensibles en un teléfono perdido.

### 6.2 Lecturas

- Los datos se piden al abrir cada pantalla y se mantienen en memoria mientras se usa la sesión; se vuelven a pedir cuando la app recupera el foco o tras una operación que los cambia.
- Las listas largas usan paginación por cursor y desplazamiento virtual.
- La búsqueda envía la consulta al servidor con una espera de unos 250 ms desde la última tecla y descarta respuestas viejas.
- Se usan respuestas condicionales (`ETag`) cuando el API las ofrece para ahorrar datos (RNF-11).

### 6.3 Conexión (RNF-02)

- Un indicador discreto muestra cuándo no hay conexión o el servicio no responde (`SERVICIO_NO_DISPONIBLE`), y las acciones de escritura se deshabilitan con una explicación.
- Con red lenta, los botones de confirmación muestran su progreso y no permiten un segundo toque.
- Un reintento automático solo ocurre en lecturas. Las escrituras las reintenta el usuario con el mismo `operacion_id`.

### 6.4 Operaciones idempotentes (RF-44, BE-83)

1. Al iniciar la confirmación de un documento (venta, entrada, baja, transferencia, conteo, devolución, anulación), la app genera un `operacion_id` y lo guarda en el borrador.
2. Si la respuesta no llega (se corta la conexión), el usuario ve «No se pudo confirmar, revisa tu conexión» y puede reintentar: se envía **el mismo** `operacion_id`, y el servidor devuelve el resultado original sin duplicar.
3. Solo se genera un identificador nuevo cuando el usuario empieza un documento distinto, o cuando edita algo después de un rechazo de negocio (por ejemplo, stock insuficiente).
4. Si el usuario no está seguro de que se registró, la app consulta primero el historial; reintentar con el mismo identificador es siempre seguro.

### 6.5 Borradores

- La venta o el documento en curso se guarda como borrador en el dispositivo (solo identificadores de producto, cantidades y datos de la operación, sin datos personales del cliente más allá de su identificador) para sobrevivir a un corte de conexión, un cierre de sesión o un cierre accidental de la app.
- El borrador pertenece al usuario y al local; se borra al confirmar con éxito, al cerrar sesión y al cambiar de usuario.
- No es una cola de operaciones: nada se envía solo cuando vuelve la conexión.

## 7. Manejo de errores del API

La PWA decide su comportamiento por el `code` del error (`application/problem+json`), no por el texto.

| `code` | Comportamiento |
| --- | --- |
| `STOCK_INSUFICIENTE` | Marca las líneas afectadas, muestra lo disponible y ofrece ajustar la cantidad |
| `PERMISO_DENEGADO` | Mensaje claro y vuelta a una pantalla permitida; indica un posible desajuste de la interfaz |
| `NEGOCIO_SUSPENDIDO` | Pantalla de bloqueo con los datos de contacto de soporte (FE-08) |
| `CAMBIO_CONTRASENA_REQUERIDO` | Lleva al flujo del primer ingreso (FE-02) |
| `CODIGO_DUPLICADO`, `RUC_INVALIDO`, otros de validación | Mensaje junto al campo |
| `SERVICIO_NO_DISPONIBLE` | Aviso global, escrituras deshabilitadas, reintento manual |
| 401 sin otro código | Sesión vencida o cerrada: lleva a ingresar conservando el borrador |
| Código desconocido | Mensaje genérico con el identificador de correlación para soporte |

Los mensajes usan lenguaje cotidiano y sin términos contables en las pantallas de venta (RNF-01).

## 8. Plataforma PWA

### 8.1 Instalación

- Manifiesto con nombre, nombre corto, `display: standalone`, `start_url`, color de tema y de fondo, idioma `es-EC`, íconos normales y enmascarables (192 y 512 px).
- En Android se captura el evento de instalación y se ofrece instalar tras un uso con éxito (por ejemplo, después de la primera venta), no al abrir.
- En iPhone se muestran instrucciones de «Añadir a pantalla de inicio» si se atiende ese navegador.

### 8.2 Service worker y actualización

- El service worker **solo guarda en caché la cáscara de la app** (HTML, JavaScript, estilos, íconos y fuentes con nombres con huella). Las rutas `/api/**` van siempre a la red, sin caché, para no mostrar datos viejos ni guardar datos sensibles.
- Sin conexión, la app abre su cáscara y muestra un aviso claro; no ofrece operaciones.
- Al detectar una versión nueva, un aviso («Hay una versión nueva») permite recargar; si el usuario está en medio de una operación, la recarga espera a que termine y los borradores se conservan.
- Un encabezado de versión enviado a cada petición permite al servidor responder que el cliente está desactualizado (`426` con el código `CLIENTE_DESACTUALIZADO`, BE-97), y la app obliga a recargar.

### 8.3 Fotos (RNF-11)

- Se capturan con la cámara o la galería, se reducen en un `canvas` a un máximo cercano a 1024 px por lado y se comprimen (WebP o JPEG) hacia unos 150 a 250 KB antes de subirse.
- Se suben directamente a la URL prefirmada que entrega el backend; el producto guarda solo la referencia.
- Las listas cargan las imágenes de forma diferida y en miniatura.

## 9. Seguridad y privacidad del cliente

- **Política de seguridad de contenido (CSP)** estricta: sin scripts en línea ni orígenes de terceros; solo el dominio propio, el API y el almacenamiento de fotos.
- Angular escapa lo que se interpola; está prohibido `bypassSecurityTrust*` y `innerHTML` con datos del usuario, y una regla de ESLint lo hace cumplir.
- Sin analítica ni scripts de terceros que reciban datos del usuario. Los errores del cliente se envían al propio backend (BE-96), sin servicios externos de registro, y se eliminan correos, nombres, identificaciones y cualquier dato personal antes de enviar (RNF-09).
- Cabeceras de seguridad servidas junto con la aplicación (HSTS, `X-Content-Type-Options`, política de referente y de permisos limitada a cámara).
- Al cerrar sesión se borran la memoria de la aplicación, el borrador y el estado del usuario.
- Revisión de dependencias en la integración continua y bloqueo de versiones con el archivo de bloqueo.
- Los mensajes de error no revelan si un correo existe en la recuperación de acceso (RF-47).

## 10. Rendimiento y consumo de datos (RNF-02, RNF-03, RNF-11)

| Objetivo | Meta propuesta | Cómo se mide |
| --- | --- | --- |
| Paquete inicial de JavaScript | 200 KB comprimidos como máximo; el resto, por rutas y bajo demanda | Presupuestos de `angular.json` que fallan la compilación |
| Primer contenido visible en un Android de gama baja con 3G | Menos de 3 s | Lighthouse en la integración continua con red y CPU limitadas |
| Pantallas principales | Menos de 2 s con 2.000 productos y 50.000 movimientos | Prueba con datos sintéticos (RNF-03) |
| Búsqueda | Resultados en menos de 1 s | Prueba con 2.000 ítems |
| Venta de un producto | 3 toques o menos | Prueba de usabilidad (RNF-01) |
| Consumo de datos | Fotos comprimidas, listas ligeras y respuestas condicionales | Medición de un mes de uso típico |

Técnicas: rutas y escáner con carga diferida, `OnPush` y señales, desplazamiento virtual en listas, `trackBy`, imágenes diferidas y en miniatura, sin librerías pesadas de gráficos en el MVP (el panel usa tarjetas y tablas), y fuentes del sistema o una sola familia con subconjunto.

## 11. Accesibilidad y usabilidad (RNF-01, RNF-10)

- Botones y elementos táctiles de **48 px como mínimo**; separación suficiente entre acciones destructivas.
- Texto ampliable (tamaños en unidades relativas) y contraste mínimo WCAG AA; no se comunica nada solo con el color.
- Etiquetas, foco visible, orden de tabulación lógico y roles ARIA; formularios con errores asociados al campo.
- Teclados adecuados (`inputmode`, `type`) para cantidades, dinero, teléfonos y correos.
- Lenguaje cotidiano; acciones destructivas con confirmación explícita y descripción de lo que ocurrirá.
- Revisión de cada pantalla con axe y una revisión manual con un lector de pantalla en las rutas principales.

## 12. Calidad y pruebas

- **Unitarias:** tipos `Dinero` y `Cantidad`, cálculo de vista previa de IVA y descuento, validación de formularios, directiva de permisos, acumulación del lector externo.
- **De componentes:** Testing Library sobre las pantallas de venta, producto, stock y equipo, con el API simulado a partir del contrato OpenAPI.
- **De extremo a extremo (Playwright):** ingreso y primer ingreso, venta completa con escaneo simulado, stock insuficiente, reintento con el mismo `operacion_id` tras un corte, entrada de mercadería, conteo, anulación, negocio suspendido y el menú del modo individual; con emulación de un Android de gama baja y red 3G (RNF-02).
- **Permisos por rol:** por cada rol de prueba (Vendedor, Dueño, uno con costos y uno sin ellos), la interfaz muestra solo lo permitido y el servidor rechaza lo demás (RNF-12).
- **Accesibilidad:** axe en cada pantalla de las rutas principales.
- **Contrato:** la compilación falla si el cliente generado y el código de la app dejan de coincidir; un contrato cambiado sin aviso rompe la integración continua.
- **Rendimiento:** presupuestos de tamaño y Lighthouse en la integración continua.
- **Integración continua** (por ejemplo GitHub Actions): lint, pruebas, compilación de producción, presupuestos, Lighthouse y revisión de dependencias; la rama principal solo acepta cambios en verde.

## 13. Despliegue

- Archivos estáticos publicados detrás de una CDN, con `index.html` sin caché y los archivos con huella con caché larga e inmutable.
- Dominio propio de la PWA y el API bajo el mismo dominio registrable (sección 3.3); el panel del administrador usa otro dominio y no comparte cookies.
- Configuración por entorno (dirección del API, versión de la app) inyectada al desplegar, sin secretos en el paquete.
- Entornos de desarrollo, pruebas y producción, y un entorno local contra el `docker compose` del backend.

## 14. Preparado para la fase 2

| Fase 2 | Cómo lo prepara el MVP |
| --- | --- |
| Optimización de escritorio, reportes y edición masiva (RF-71, 66) | Diseño adaptable desde el inicio; la carga con Excel ya se usa en computadora |
| Comprobante por WhatsApp o PDF (RF-64) | El detalle de venta ya está separado de la acción de compartir |
| Ventas a crédito y caja (RF-65, 68) | La venta tiene una sola forma de pago y un cliente opcional; el cobro es un paso aparte |
| Varios negocios por cuenta (RF-76) | El selector de negocio se agrega al ingresar; la app ya guarda el negocio activo |
| Etiquetas con código de barras (RF-69) | El código interno ya se muestra y se asigna a cada ítem |
| Variantes (decisión pendiente) | Duplicar producto cubre el caso hoy; un grupo de variantes se agregaría a la ficha sin cambiar la venta |

## 15. Decisiones técnicas pendientes

No quedan decisiones técnicas pendientes. Las decisiones de infraestructura, sesión, versiones, nombres provisionales y operación quedaron registradas en las secciones de este documento y en las decisiones 17 a 20 del documento general. Lo que se descubra al construir se agrega aquí.

### Descubierto al construir

- **Dinero en el API:** el backend envía dinero y cantidades como números JSON, no como cadenas decimales (como suponía la sección 2). Las columnas son de 14 dígitos, que caben sin pérdida en un `number`; los tipos `Dinero` y `Cantidad` los leen por texto y calculan siempre en decimal exacto, y envían de vuelta números.
- **Cliente generado:** se genera una carpeta por contrato OpenAPI (el contrato de autenticación del gateway está escrito a mano porque el gateway devuelve mapas sin tipo). Las funciones se invocan con `Api.invoke(función, parámetros)`.
- **Sesión inicial:** la lectura de `/cuenta/yo` sin sesión devuelve 401 de forma normal; no debe mostrarse como «sesión vencida».

