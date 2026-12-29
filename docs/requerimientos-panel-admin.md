# Requerimientos del panel de administración: app de control de inventarios

29 de diciembre de 2026 · Henry Llamuca

Este documento deriva de [requerimientos-app-inventarios.md](requerimientos-app-inventarios.md), que es la fuente de verdad del producto, y se apoya en [requerimientos-backend.md](requerimientos-backend.md), cuya superficie `/admin/api/v1/**` consume. Comparte criterios técnicos con [requerimientos-pwa.md](requerimientos-pwa.md), pero es otra aplicación, con otro dominio, otras sesiones y otros riesgos. Los identificadores RF, RNF, reglas, BE y FE remiten a esos documentos; si allí se renumera, este se actualiza.

## 1. Alcance del panel

El panel es la aplicación web que usa el **equipo que opera la plataforma** (el administrador) para dar de alta negocios, darles soporte y administrar lo que es común a todos. Es:

- **Una aplicación aparte de la PWA,** con su propio dominio, sus propias sesiones y sus propias cuentas (RF-48, RNF-04). Un administrador no es un usuario de ningún negocio.
- **Para computadora primero.** Se usa en una oficina, con teclado y pantalla grande; se adapta a una tableta, pero no se diseña para el celular. No es una PWA: no se instala ni usa service worker, para no guardar datos sensibles en el dispositivo.
- **Más restringida que la PWA.** El administrador **no ve ni modifica datos de un negocio** salvo que un dueño le dé el acceso de soporte, y entonces solo los consulta, sin acciones de edición, y cada acceso queda registrado (RF-48).
- **Solo presentación y captura.** Toda regla, permiso y validación la hace el servidor; la interfaz guía y evita errores, pero nunca es la autoridad (RNF-12).

Fuera del alcance del MVP: cobro y planes de pago (RF-72), medición de uso por negocio (RF-74), roles de soporte con permisos distintos (RF-73), alta de administradores desde la pantalla (se crean por script, RF-59), y cualquier edición de datos de un negocio.

## 2. Quién usa el panel

En el MVP hay **al menos dos administradores**, con los mismos permisos, creados directamente en la base de datos sin pantalla de registro (RF-59). Cada uno puede restablecer el acceso del otro. En la fase 2 se agregan roles de soporte con permisos distintos (RF-73), por lo que cada acción del panel se declara con un permiso de administrador desde el inicio, aunque hoy todos los tengan.

## 3. Stack tecnológico

Es el mismo de la PWA, para reutilizar conocimiento, interfaz y cliente de API (comparten un solo espacio de trabajo de Angular, sección 4).

| Capa | Elección | Motivo |
| --- | --- | --- |
| Framework | Angular (última versión estable al iniciar), componentes independientes, señales y detección sin zona | Igual que la PWA |
| Lenguaje | TypeScript en modo estricto | Evita errores de tipos |
| Interfaz | Angular Material con el CDK y el mismo tema base que la PWA, con diseño de escritorio | Tablas, diálogos y accesibilidad ya resueltos |
| Tablas y filtros | Tabla de Material con paginación y orden en el servidor | Los listados de negocios y registros pueden crecer |
| Formularios | Formularios reactivos tipados | Validación clara |
| Cliente de API | Generado desde el OpenAPI de la superficie `/admin/api/v1` | Un contrato único |
| Código QR | Generación en el navegador solo para mostrar la inscripción del segundo factor | Se descarga bajo demanda y no se guarda |
| Pruebas | Vitest o Jest con Testing Library, Playwright para extremo a extremo y axe | Ver sección 11 |
| Idioma | Solo español de Ecuador (`es-EC`) | Igual que la PWA |
| Aplicación web | **Sin service worker y sin manifiesto de instalación** | No guardar datos de negocios en el equipo |

## 4. Arquitectura de la aplicación

```text
panel-admin/
  src/app/
    nucleo/            # sesión del administrador, permisos, interceptores, errores, reloj
    compartido/        # tablas, diálogos de confirmación, pipes, directivas
    api/               # cliente generado desde el OpenAPI de /admin/api/v1
    funciones/
      acceso/          # ingreso, segundo factor, recuperación, inscripción
      inicio/          # resumen
      negocios/        # lista, ficha, alta, ciclo de vida
      tramites/        # recuperación, cambio de correo, cambio de dueño, corrección de datos, bajas
      soporte/         # consulta de solo lectura de un negocio con acceso
      catalogos/       # tarifas de IVA, formas de pago, tipos de negocio, contacto
      registro/        # registro del administrador
      cuenta/          # perfil, contraseña, restablecer al otro administrador
```

Cada función se carga de forma diferida y no importa archivos de otra.

**Espacio de trabajo compartido.** El panel y la PWA viven en un mismo espacio de trabajo de Angular, como dos aplicaciones (`projects/pwa` y `projects/admin`), con bibliotecas comunes (`projects/ui` para el tema y los componentes, y `projects/api-client` para el cliente generado). Se compilan y despliegan por separado.

- **Un solo punto de entrada:** el panel habla únicamente con el gateway en su perfil `plataforma` (`/admin/api/v1/**`), nunca con un servicio directo (documento del backend, sección 3.2).
- **Sesión:** cookie HttpOnly, Secure y SameSite emitida por el gateway del perfil `plataforma`, **distinta y sin compartir con la PWA**; el JavaScript nunca ve el token. El interceptor envía las credenciales y el encabezado anti-CSRF.
- **Sin datos persistentes en el equipo:** nada de `localStorage`, `IndexedDB` ni caché con datos de negocios o de cuentas; el estado vive solo en memoria y se borra al cerrar sesión.
- Toda acción de lectura o escritura sobre cuentas o datos de negocios pasa por el servidor, que la registra.

## 5. Requerimientos funcionales del panel

La columna «RF/BE» indica de dónde sale cada uno. «Permiso» no se muestra porque en el MVP todos los administradores tienen todas las acciones; cada acción lleva, aun así, su permiso de administrador (sección 2).

### 5.1 Acceso y seguridad del administrador

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| AD-01 | Ingresar con correo, contraseña y un código de un solo uso (segundo factor) | RF-59, BE-25 | Sin pantalla de registro; la contraseña y el código se piden en pasos separados; los errores no dicen cuál falló |
| AD-02 | Primer ingreso de un administrador: cambiar la contraseña, inscribir el segundo factor con un código QR o una clave y guardar los códigos de recuperación | RF-59 | Mientras esté pendiente, solo se ve este flujo; los códigos de recuperación se muestran una sola vez |
| AD-03 | Recuperar la contraseña con un enlace enviado al correo, de 1 hora y un solo uso | RF-59, 54, BE-07 | El segundo factor sigue siendo obligatorio al ingresar |
| AD-04 | Restablecer el acceso del otro administrador (contraseña y segundo factor) tras verificar su identidad | RF-59, BE-25 | El otro administrador debe inscribir su segundo factor de nuevo en su siguiente ingreso; queda registrado |
| AD-05 | Cambiar la propia contraseña y ver y cerrar las propias sesiones | RF-50, 52 | |
| AD-06 | Pedir de nuevo el segundo factor antes de las acciones más sensibles (baja, cambio de dueño, corrección de RUC, restablecimiento de contraseñas, cambios de tarifas) | RF-59 | Reautenticación reciente; ver sección 15 |
| AD-07 | Cerrar la sesión por inactividad y al cerrar el navegador, con un aviso antes de hacerlo | RF-52 | Tiempo por definir; más corto que el de los negocios |
| AD-08 | Bloquear la cuenta tras varios intentos fallidos y avisar al otro administrador | RF-51 | Mismo criterio que los negocios: 5 intentos y 15 minutos |

### 5.2 Inicio

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| AD-10 | Resumen con negocios por estado (activo, suspendido, dado de baja), altas pendientes o fallidas, solicitudes de baja abiertas y trámites de soporte abiertos | RF-56, 62 | Cada cifra lleva al listado filtrado; sin datos de ventas ni de stock de ningún negocio |

### 5.3 Negocios

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| AD-20 | Buscar negocios por nombre, dueño o estado, con paginación y orden | RF-56 | También por RUC; se busca sin distinguir mayúsculas ni tildes |
| AD-21 | Ver la ficha de un negocio: RUC, razón social, tipo de contribuyente, régimen, tipo de negocio, estado, plan, fecha de alta, dueños y cantidad de locales | RF-55, 62 | Solo datos de la ficha; no se muestran ventas ni stock |
| AD-22 | Dar de alta un negocio con el RUC, la razón social, el tipo de contribuyente, el régimen, el tipo de negocio, el primer local y la cuenta de su primer dueño | RF-55, BE-20 | Ver sección 6 |
| AD-23 | Ver el avance del alta (pasos de la saga) y reintentar los pasos pendientes | RF-55, BE-20 | Estados `alta_pendiente`, `activo` y `alta_fallida` |
| AD-24 | Suspender un negocio, indicando el motivo | RF-48, 62, BE-21 | Confirmación explícita; los usuarios del negocio ven el mensaje de suspensión con los datos de contacto; los datos se conservan |
| AD-25 | Reactivar un negocio suspendido o dado de baja | RF-48, 62, BE-21 | Confirmación explícita; queda registrado quién y por qué |
| AD-26 | Dar de baja un negocio, indicando el motivo | RF-45, 48, 62, BE-21 | Confirmación reforzada (escribir el RUC); el negocio se inactiva sin borrar datos y se avisa a todos los dueños; los dueños ya no pueden entrar a descargar su información |
| AD-27 | Corregir el RUC, la razón social o el tipo de contribuyente tras verificar los documentos | RF-58, BE-22 | El RUC nuevo cumple las mismas validaciones y unicidad del alta; se guarda el valor anterior y se avisa a los dueños por correo |

### 5.4 Trámites de soporte

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| AD-30 | Bandeja de trámites de soporte con su estado (abierto, verificado, rechazado, cerrado) y los filtros por tipo, negocio y fecha | RF-60 | Tipos: recuperación de acceso, cambio de correo de un dueño, cambio de dueño, corrección de datos del negocio y solicitud de baja |
| AD-31 | Asistente de verificación de identidad, con la lista de lo que debe comprobarse según el tipo de trámite y el resultado de cada comprobación | RF-60, BE-22 | Cédula o RUC, correo registrado y datos del negocio; para un empleado, confirmación del dueño; para un cambio de dueño, el documento que acredite el traspaso; **no se suben ni se guardan copias de documentos** |
| AD-32 | Registrar quién verificó, qué verificó y cuándo, y rechazar el trámite si la verificación falla | RF-60 | La verificación es obligatoria antes de cualquier cambio de cuenta |
| AD-33 | Asignar una contraseña temporal a una cuenta tras la verificación | RF-47, 49, 60, BE-22 | Se genera con un valor aleatorio seguro y se muestra **una sola vez**; caduca a los 7 días; ver sección 7 sobre cómo se entrega |
| AD-34 | Cambiar el correo de un dueño tras verificarlo | RF-60, BE-22 | Se avisa al correo anterior y al solicitante; el correo nuevo no puede existir ya en la plataforma |
| AD-35 | Reemplazar a un dueño | RF-57, BE-22 | El dueño nuevo recibe nombre, correo y contraseña temporal; el anterior pierde el acceso al instante y se avisa a los demás dueños; ver la restricción por tipo de contribuyente en la sección 6.3 |
| AD-36 | Atender las solicitudes de baja enviadas por los dueños, con verificación de identidad | RF-45, 60 | Al aprobarla se ejecuta AD-26; si se rechaza, se informa al solicitante |

### 5.5 Soporte con acceso a los datos de un negocio

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| AD-40 | Mostrar qué negocios han dado el acceso de soporte y desde cuándo | RF-48, BE-24 | El dueño lo da y lo quita en cualquier momento y no vence solo |
| AD-41 | Entrar a consultar un negocio con acceso, pidiendo antes el motivo de la consulta | RF-48, BE-24 | El motivo se guarda en el registro del administrador; se propone que sea obligatorio (sección 15) |
| AD-42 | Consultar de solo lectura el stock, el kárdex y el historial de ventas del negocio | RF-48, BE-24, RF-27, 35 | Sin botones de crear, editar, anular, devolver ni ajustar; los datos vienen de los endpoints de soporte de solo lectura |
| AD-43 | Mostrar siempre un aviso de «Modo soporte: solo lectura, cada acceso queda registrado» con el negocio consultado | RF-48 | Visible en todas las pantallas de consulta |
| AD-44 | Perder el acceso al instante si el dueño lo quita, y avisarlo | RF-48 | La pantalla se bloquea y vuelve a la ficha del negocio |
| AD-45 | Respetar las mismas reglas de visibilidad de costos que la PWA | RF-27, 34 | Por defecto el administrador **no** ve costos ni utilidad; ver sección 15 |

### 5.6 Catálogos globales

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| AD-50 | Administrar las tarifas de IVA: nombre, porcentaje y fecha desde la que rigen | RF-38, BE-23 | Viene precargado lo vigente en Ecuador (incluidas 0 %, exento y no objeto); un cambio rige solo para ventas nuevas desde su fecha |
| AD-51 | Desactivar una tarifa indicando cuál la reemplaza | RF-38, regla 23, BE-81 | La reemplazante es obligatoria; la app muestra a cuántos productos afecta y avisa que los dueños serán notificados |
| AD-52 | Administrar las formas de pago: agregar, editar e inactivar | RF-61, BE-23 | Vienen efectivo, transferencia y tarjeta; una forma usada se inactiva y no se borra |
| AD-53 | Administrar los tipos de negocio: nombre, si los productos nuevos controlan lotes y caducidad, unidades y presentaciones sugeridas y categorías típicas | RF-40, BE-23 | Los valores se aplican solo a productos nuevos; el administrador agrega y edita sin una nueva versión de la app |
| AD-54 | Definir los números de contacto y de WhatsApp de soporte | RF-48, BE-23 | Se muestran en la app de los negocios y en el mensaje de suspensión |
| AD-55 | Ver el plan y el estado de cada negocio | RF-62 | En el MVP existe un solo plan, el gratuito; el plan se muestra pero no se cambia |

### 5.7 Registro del administrador

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| AD-60 | Consultar el registro de acciones del administrador con filtros por administrador, tipo de acción, negocio y fecha | RF-59, BE-26 | Solo lectura; sin editar ni borrar |
| AD-61 | Mostrar en cada entrada quién, qué, sobre qué cuenta o negocio, cuándo, el valor anterior y el nuevo, y el motivo cuando exista | RF-59 | Cubre altas, suspensiones, reactivaciones, bajas, restablecimientos, cambios de tarifas, planes y catálogos, y cada acceso de soporte |
| AD-62 | Una entrada de acceso de soporte muestra el negocio, el administrador, el motivo y el periodo consultado | RF-48 | |

### 5.8 Plataforma técnica del panel

| ID | Requerimiento | RF/BE | Notas |
| --- | --- | --- | --- |
| AD-90 | Traducir cada código de error del API a un mensaje claro en español | RNF-01 | Sección 8 |
| AD-91 | Propagar un identificador de correlación en cada petición | BE-95 | |
| AD-92 | Confirmación explícita en toda acción que cambia una cuenta o el estado de un negocio, con descripción de sus efectos | RF-48, 59 | Las más graves piden escribir el RUC o repetir el segundo factor |
| AD-93 | No registrar ni mostrar de nuevo contraseñas temporales ni códigos de recuperación después de la primera vez | RF-60 | Sección 7 |
| AD-94 | Avisar y obligar a recargar cuando la versión del panel sea incompatible con el API | BE | Como en la PWA, con un código por definir con el backend |

## 6. Flujos clave

### 6.1 Alta de un negocio (RF-55, BE-20)

1. El administrador captura el RUC, la razón social, el tipo de contribuyente (persona natural o sociedad), el régimen, el tipo de negocio y el nombre del primer local (por defecto, el del negocio).
2. Captura el nombre y el correo del primer dueño. La contraseña temporal se **genera** con un valor aleatorio seguro y se muestra una vez al terminar.
3. El formulario valida el RUC mientras se escribe (13 dígitos, terminación `001`, dígito verificador) como ayuda; el servidor decide.
4. Al confirmar, el panel envía la solicitud con un identificador de alta (`alta_id`) y muestra el avance de los pasos.
5. Rechazos con explicación: si el RUC ya existe, se muestra el nombre del negocio que lo tiene; si el correo ya tiene cuenta, se muestra a qué negocio pertenece (RF-55).
6. Si un paso falla, el negocio queda `alta_pendiente`, el panel lo indica y ofrece **reintentar**; reintentar es seguro por la idempotencia del alta. Si el correo se ocupó mientras tanto, el alta queda `alta_fallida`.
7. Al terminar se muestra la contraseña temporal una sola vez, con un botón para copiarla y una advertencia de entregarla por un medio distinto al correo del trámite.

### 6.2 Trámite de soporte con verificación (RF-60)

1. Se crea o abre un trámite con el negocio, el solicitante y el tipo.
2. El asistente muestra la lista de verificación del tipo; el administrador marca lo comprobado y puede dejar una nota breve (sin datos de los documentos).
3. Si la verificación falla, el trámite se rechaza y se avisa al solicitante en su correo registrado.
4. Si se verifica, se habilita la acción del trámite (contraseña temporal, cambio de correo, reemplazo de dueño, corrección de datos o baja), que pide de nuevo el segundo factor.
5. Se registra quién verificó, qué verificó y cuándo; no se conserva copia de los documentos.

### 6.3 Reemplazo de dueño según el tipo de contribuyente (RF-57)

- **Sociedad:** se puede cambiar un dueño por otro tras verificar el documento que acredite el traspaso.
- **Persona natural:** solo se corrigen datos del **mismo titular** (por ejemplo, correo o contraseña perdidos). Un traspaso a otra persona exige crear un negocio nuevo con el RUC del nuevo titular; el panel lo explica y no ofrece reemplazar en ese caso.
- El panel no permite quitar ni desactivar al último dueño (BE-13).

## 7. Seguridad y privacidad del panel

- **Dominio y sesión propios.** Cookie distinta y de solo ese dominio; no comparte nada con la PWA ni se acepta una sesión de la PWA en el panel, y viceversa.
- **Segundo factor obligatorio** para toda sesión del administrador, y reautenticación para las acciones sensibles (AD-06).
- **Red.** El panel no se restringe por red (decisión tomada): se puede abrir desde cualquier lugar, por lo que el segundo factor obligatorio, la reautenticación en las acciones sensibles y el bloqueo por intentos fallidos son las defensas.
- **Contraseñas temporales.** Se generan en el servidor, se muestran una sola vez, no se guardan en el registro, ni en el correo, ni en la memoria del navegador más allá de esa pantalla, y caducan a los 7 días. Se entregan por un medio distinto al de la solicitud (RF-60).
- **Datos personales.** El panel maneja correos, cédulas y RUC de terceros; se muestran solo cuando hacen falta, no se guardan en el equipo y el registro del administrador no copia documentos (RNF-09).
- **Política de seguridad de contenido (CSP)** estricta, sin scripts de terceros ni analítica; cabeceras de seguridad (HSTS, `X-Content-Type-Options`, política de referente); sin `bypassSecurityTrust*` ni `innerHTML` con datos externos.
- **Solo lectura en soporte.** El panel no tiene en su código llamadas de escritura a datos de negocios, y el servidor las rechazaría igual (BE-24, BE-91). Una prueba lo comprueba.
- **Acciones registradas.** Todo lo que cambia una cuenta, un negocio o un catálogo, y todo acceso de soporte, queda en el registro inalterable (RF-59).
- Revisión de dependencias en la integración continua y bloqueo de versiones.

## 8. Manejo de errores del API

El panel decide su comportamiento por el `code` del error (`application/problem+json`). Los códigos propuestos para esta superficie se acuerdan con el backend.

| `code` | Comportamiento |
| --- | --- |
| `RUC_INVALIDO` | Mensaje junto al campo |
| `RUC_YA_EXISTE` | Rechaza el alta y muestra el nombre del negocio que lo tiene |
| `CORREO_YA_EXISTE` | Rechaza y muestra a qué negocio pertenece la cuenta |
| `ULTIMO_DUENO` | Explica que el negocio debe conservar al menos un dueño |
| `ACCESO_SOPORTE_NO_OTORGADO` | Bloquea la consulta y explica que el dueño no ha dado el acceso |
| `REAUTENTICACION_REQUERIDA` | Pide el segundo factor y reintenta la acción |
| `ALTA_PENDIENTE` | Muestra el avance y ofrece reintentar el paso que falló |
| `SERVICIO_NO_DISPONIBLE` | Aviso global y reintento manual; las acciones de escritura se deshabilitan |
| 401 sin otro código | Sesión vencida: lleva a ingresar |
| `PERMISO_DENEGADO` | Mensaje claro; indica un desajuste de la interfaz |
| Código desconocido | Mensaje genérico con el identificador de correlación |

## 9. Usabilidad, accesibilidad y rendimiento

- **Diseño de escritorio.** Tablas con filtros visibles, atajos de teclado en el buscador y acciones masivas **no** previstas en el MVP.
- **Prevención de errores.** Acciones destructivas o irreversibles con confirmación y, en las más graves, escribir el RUC; resumen de efectos antes de confirmar.
- **Accesibilidad (RNF-10).** Contraste WCAG AA, foco visible, navegación completa con teclado, etiquetas y roles ARIA, y objetivos táctiles de 48 px mínimo donde se use en tableta; revisión con axe.
- **Rendimiento.** Paquete inicial de JavaScript de 300 KB comprimidos como máximo (la restricción es menor que en la PWA porque el equipo del administrador es de oficina), rutas con carga diferida y paginación en el servidor. Las pantallas principales abren en menos de 2 s.
- **Lenguaje.** Español claro, con los términos del soporte y del SRI donde corresponda; sin jerga técnica.

## 10. Lo que el panel exige al backend

El documento del backend define las capacidades (BE-20 a BE-26) pero no todos los recursos que este panel necesita. Para evitar sorpresas en la construcción, el contrato de `/admin/api/v1` debe incluir:

| Necesidad del panel | Detalle |
| --- | --- |
| Resumen de inicio | Conteo de negocios por estado, altas pendientes o fallidas, solicitudes de baja y trámites abiertos (AD-10) |
| Lista y ficha de negocios | Búsqueda por nombre, dueño, RUC y estado con paginación y orden (AD-20, 21) |
| Alta con saga | Crear, consultar el avance por paso y reintentar un paso (AD-22, 23) |
| Ciclo de vida | Suspender, reactivar y dar de baja con motivo, y la reactivación de un negocio dado de baja (AD-24 a 26) |
| Trámites de soporte | Modelo de trámite con tipo, estado, lista de verificación y resultado; acciones que dependen de un trámite verificado (AD-30 a 36) |
| Solicitudes de baja | Listar y resolver las solicitudes enviadas por los dueños (AD-36) |
| Contraseñas temporales | Generarlas en el servidor, mostrarlas una vez y caducar a los 7 días (AD-33) |
| Reautenticación | Verificar un segundo factor reciente para las acciones sensibles (AD-06) |
| Soporte de solo lectura | Endpoints de consulta de stock, kárdex y ventas de un negocio con acceso vigente, con motivo obligatorio y sin costos por defecto (AD-40 a 45) |
| Vista previa de IVA | Cantidad de productos afectados por desactivar una tarifa (AD-51) |
| Catálogos globales | CRUD de tarifas, formas de pago, tipos de negocio y datos de contacto (AD-50 a 54) |
| Registro del administrador | Consulta con filtros, solo lectura (AD-60 a 62) |
| Cuentas de administrador | Restablecer el acceso del otro administrador (AD-04); listar y cerrar sesiones propias (AD-05) |

## 11. Calidad y pruebas

- **Unitarias:** validador de RUC como ayuda, generación y presentación única de contraseñas temporales, lógica de pasos del alta y del asistente de verificación.
- **De componentes:** Testing Library sobre el alta, el asistente de trámites, las confirmaciones reforzadas y las tablas, con el API simulado desde el contrato.
- **De extremo a extremo (Playwright):** ingreso con segundo factor, primer ingreso, alta completa, alta con fallos y reintento, suspensión y reactivación, baja con confirmación reforzada, trámite de recuperación con verificación, reemplazo de dueño de sociedad y de persona natural, consulta de soporte con y sin acceso, y pérdida del acceso durante la consulta.
- **Solo lectura de soporte:** una prueba recorre todas las pantallas de soporte y confirma que no hay acciones de escritura ni llamadas de escritura al API.
- **Seguridad:** la sesión del panel no sirve en la PWA y viceversa, acciones sensibles sin reautenticación son rechazadas, contraseñas temporales no se repiten en pantalla ni en el registro.
- **Accesibilidad:** axe en las pantallas principales.
- **Contrato:** la compilación falla si el cliente generado deja de coincidir con el código.
- **Integración continua:** lint, pruebas, compilación de producción, presupuestos de tamaño y revisión de dependencias; la rama principal solo acepta cambios en verde.

## 12. Despliegue

- Archivos estáticos detrás de una CDN, en un dominio propio distinto del de la PWA, con `index.html` sin caché y archivos con huella con caché larga.
- Gateway en su perfil `plataforma`, con CORS restringido solo al dominio del panel.
- Entornos de desarrollo, pruebas y producción; en local contra el `docker compose` del backend, con un administrador de pruebas creado por script.
- Configuración por entorno sin secretos en el paquete.

## 13. Preparado para la fase 2

| Fase 2 | Cómo lo prepara el MVP |
| --- | --- |
| Roles de soporte con permisos distintos (RF-73) | Cada acción del panel ya lleva su permiso de administrador; solo se agrega la gestión de roles |
| Planes y cobros (RF-72) | El plan y el estado ya se muestran por negocio; se agregan planes, consumo y pagos |
| Medición de uso por negocio (RF-74) | La ficha del negocio tiene espacio para última actividad y ventas por semana |
| Facturación electrónica (RF-63) | Se agregan el estado del proveedor y el consumo de facturas por negocio |
| Segundo factor para dueños (RF-73) | El asistente de inscripción del administrador se reutiliza |
| Alta de administradores desde la pantalla | Hoy se hace por script; la pantalla se agrega con el rol de soporte |

## 14. Decisiones que ya están tomadas

Estas decisiones ya están tomadas y no se vuelven a discutir aquí. Las dos primeras se tomaron al resolver los pendientes: el panel y la PWA comparten un solo espacio de trabajo de Angular, con dos aplicaciones, despliegues, dominios y sesiones separados; y el panel no se restringe por red, pero exige reautenticación con segundo factor en las acciones sensibles (AD-06). Las demás salen del documento general: solo el administrador crea, suspende, reactiva y da de baja negocios; los dueños solo pueden solicitar la baja; el administrador no ve datos de un negocio sin el acceso de soporte que da el dueño; el RUC no se corrige sin verificar documentos; el panel usa credenciales de servicio con la separación descrita en el backend (decisión 14 y sección 7.5 del documento del backend); no hay registro libre de negocios ni de administradores.

## 15. Decisiones técnicas pendientes

- [ ] ¿Tiempo de inactividad de la sesión del administrador? Se propone un valor corto (por ejemplo, 30 minutos de inactividad y un máximo de 12 horas por sesión), distinto del de los negocios.
- [ ] ¿El motivo de una consulta de soporte es obligatorio (AD-41)? Se recomienda, para que cada acceso sea trazable.
- [ ] ¿El administrador ve costos y utilidad de un negocio en modo soporte? Hoy se propone que no; el documento general no lo define.
- [ ] ¿Cómo se entrega la contraseña temporal por un medio distinto al de la solicitud (llamada, mensajería)? Es un procedimiento operativo que debe documentarse con el equipo de soporte, junto con el procedimiento de verificación de identidad (RF-60).
- [ ] ¿El número mínimo de administradores es dos y quién custodia sus accesos? Se debe definir antes del lanzamiento.
- [ ] ¿Dominio del panel, nombre visible e identidad visual?
- [ ] ¿Códigos de error y recursos de la sección 10 acordados con el backend antes de construir?
