# Requerimientos: app de control de inventarios para microempresas

16 de diciembre de 2026 · Actualizado el 23 de diciembre de 2026 · Henry Llamuca

## Resumen

La primera versión (MVP) controla cinco cosas, 100 % en línea: locales, productos, stock, ventas y clientes. Son 62 requerimientos funcionales. Otros 19 quedan para fases posteriores, incluida la facturación electrónica.

Tres decisiones marcan el producto:

- **Simplicidad primero.** El usuario típico no lleva control formal, así que registrar una venta debe ser tan rápido como anotarla.
- **Un solo kárdex.** Todo cambio de stock queda como un movimiento con fecha, usuario y motivo. El stock nunca se edita a mano.
- **Facturación electrónica en la fase 2.** Es la mayor oportunidad frente a la competencia, pero añade obligaciones ante el SRI.

**Modelo comercial.** El MVP se ofrece gratis, con solo el control de inventario. En la fase 2, con la facturación electrónica, se cobra con planes mensuales y anuales y un límite de facturas; los negocios gratuitos siguen con el control de inventario sin interrupción y la facturación solo se habilita con un plan de pago. La venta es directa y no hay autorregistro: solo el administrador de la plataforma da de alta los negocios, con control por RUC y correo electrónico.

El lanzamiento será solo en Ecuador, con precios y costos en dólares. Los umbrales numéricos (tiempos, volúmenes, metas) son propuestas que se deben validar con usuarios.

## Hallazgos de la investigación

### El mercado es grande y poco digitalizado

- Ecuador tiene 1.151.931 microempresas, el 92,8 % de las empresas registradas en 2025 ([INEC, REEM 2025](https://www.ecuadorencifras.gob.ec/documentos/web-inec/Estadisticas_Economicas/Registro_Empresas_Establecimientos/2025/Semestre_II/Principales_Resultados_REEM_2025.pdf)).
- El 59,3 % de la población tiene teléfono inteligente y el 71,3 % de los hogares tiene internet ([INEC, julio de 2025](https://www.ecuadorencifras.gob.ec/tecnologias-de-la-informacion-y-comunicacion-tic/)). La app será 100 % en línea, así que cada negocio necesitará wifi o datos móviles.
- En 90 microempresas de calzado de Gualaceo, el 57 % no controla su inventario y el 64 % nunca usa herramientas tecnológicas ([Universidad Católica de Cuenca, 2023](https://dspace.ucacue.edu.ec/bitstreams/c6cff844-4a1b-45ea-8871-5f1cdde469c7/download)). Es una muestra local y de un solo sector.
- Los problemas habituales son registros incompletos, pérdidas por deterioro, robos y falta de conteos físicos. El dueño suele concentrar casi todas las tareas ([PUCE, 2026](https://repositorio.puce.edu.ec/bitstreams/b7e4cde0-9c00-4145-9a1a-514f392e7ed3/download)).

### Qué ofrecen las apps de referencia

| Aspecto | Treinta | Loyverse | Implicación para la app |
| --- | --- | --- | --- |
| Varios locales | No consta en la ficha revisada | Transferencias entre tiendas | MVP |
| Stock y alertas | Tiempo real, variantes y aviso de stock bajo | Seguimiento por artículo y aviso diario de stock bajo | MVP: mínimo esperado |
| Conteo físico | [Conteo comparado con lo registrado](https://apps.apple.com/app/id1644703591) | Total o parcial, con escáner o manual | MVP |
| Ajustes por daño o pérdida | No consta en la ficha revisada | Sí | MVP |
| Órdenes de compra | No consta en la ficha revisada | Sí | Fase 2 |
| Facturación electrónica | Colombia, México, Argentina y Brasil | No consta en la ficha revisada | Fase 2: Ecuador no aparece cubierto |
| Venta sin conexión | No consta en la ficha revisada | Sí, sincroniza al reconectar | Fuera del alcance: 100 % en línea |
| Precio publicado | USD 9,99 a 19,99 al mes | Base gratuita; [inventario avanzado USD 25 al mes por tienda](https://loyverse.com/advanced-inventory) | Referencia para el plan de pago |

Fuentes: [ficha de Treinta](https://www.softwareadvice.co.uk/software/552153/Treinta), [funciones de Loyverse](https://loyverse.com/features). Los precios varían por país.

### Qué exige la normativa en Ecuador

- **Facturación:** desde el 1 de enero de 2026 los comprobantes electrónicos se transmiten al SRI [en el momento de emitirlos](https://www.primicias.ec/economia/transmision-facturas-electronicas-sri-enero2026-contribuyentes-102100/).
- **Excepción:** los negocios populares del RIMPE, con ingresos anuales menores a USD 20.000, [pueden usar notas de venta](https://kchcomunicacion.com/2026/08/24/la-facturacion-electronica-ya-transmite-el-94-de-las-transacciones-en-tiempo-real/). Muchos usuarios podrían empezar sin facturación electrónica.
- **Proveedores de software:** quien ofrezca facturación electrónica [debe registrarse en el SRI](https://www.primicias.ec/economia/sri-facturacion-electronica-proveedores-contribuyentes-registro-comprobantes-129013/), y su RUC debe constar en las facturas de sus clientes.
- **Datos personales:** la ley obliga a atender derechos como acceso, rectificación, eliminación y portabilidad. También fija [cinco días para notificar vulneraciones](https://www.globalsuitesolutions.com/es/claves-proyecto-ley-organica-proteccion-de-datos-personales-ecuador/). Este resumen es de un blog comercial, así que conviene confirmarlo con un abogado.
- **Costeo:** la NIIF para PYMES usa [FIFO o promedio ponderado](https://www.forvismazars.com/uy/es/insights/nuestras-publicaciones/contabilidad-outsourcing/seccion-13-de-las-niif-para-pymes) en los inventarios comunes.

## Alcance, usuarios y roles

La app atiende a negocios que compran y revenden productos, con 1 a 9 personas y uno o varios locales: tiendas, bazares, papelerías, ferreterías, ropa, cosméticos y ventas por redes.

**Incluido en el MVP:** locales, productos, stock, ventas y clientes, más lo básico para que funcionen (cuenta, usuarios y roles, resguardo de datos y administración de la plataforma).

**Fuera del alcance:** contabilidad completa, nómina, declaración de impuestos, manufactura compleja y uso sin conexión.

**El negocio.** Es la entidad central: representa a un contribuyente con un único RUC, y sus datos son del negocio, no de cada dueño. Tiene una ficha con RUC, razón social, tipo de contribuyente (persona natural o sociedad), régimen tributario, nombre comercial, tipo de negocio, tarifa de IVA habitual, dirección, correo y teléfono. El RUC no puede repetirse en la plataforma, ni siquiera frente a negocios suspendidos o dados de baja, y solo el administrador puede corregirlo junto con la razón social y el tipo de contribuyente. Un negocio tiene uno o varios locales (establecimientos del SRI), y sus dueños y empleados acceden a él mediante una membresía.

Hay tres clases de usuarios, cada una con su propio acceso:

- **Administrador de la plataforma:** el equipo que opera la app y da soporte. Trabaja en una aplicación web separada, con su propio dominio y sus propias sesiones (RF-48). Sus cuentas no se mezclan con las de los negocios.
- **Dueños:** uno o varios por negocio. Tienen todos los permisos y son los únicos que administran al equipo, los roles y la configuración.
- **Empleados:** cada uno tiene un rol que define qué puede hacer y locales asignados que definen dónde. Los roles los crea y edita el dueño a partir de un catálogo de permisos que define la plataforma. Cada negocio nace con dos roles: Dueño y Vendedor; el dueño puede crear otros, como contador o bodeguero, para repartir responsabilidades.

Los dueños y empleados usan la misma aplicación (PWA); lo que ven y pueden hacer depende de su rol y se valida siempre en el servidor (RNF-12).

**Permisos que se pueden dar a cualquier rol.** El dueño los tiene todos; la columna indica lo que trae el rol Vendedor al crearse el negocio, que el dueño puede cambiar.

| Permiso | Vendedor (inicial) |
| --- | --- |
| Ver el stock de sus locales asignados | Sí |
| Registrar ventas | Sí |
| Ver todas las ventas de sus locales (sin este permiso, solo las propias) | No |
| Anular ventas | No |
| Registrar devoluciones | No |
| Registrar entradas de mercadería | No |
| Dar de baja por daño, caducidad, robo o consumo propio | No |
| Transferir productos entre locales | No |
| Hacer conteos físicos | Sí |
| Aprobar los ajustes de un conteo | No |
| Crear, editar y eliminar productos, presentaciones y unidades propias | No |
| Cambiar precios | No |
| Administrar categorías | No |
| Definir stock mínimo y control de lotes | No |
| Hacer la carga inicial con Excel | No |
| Ver costos y utilidad | No |
| Crear, consultar y editar clientes | Sí |
| Desactivar clientes | No |

**Permisos reservados al rol Dueño** (no se pueden dar a otros roles): administrar locales, equipo, roles y dueños; ver el registro de acciones y de ingresos; configurar el negocio; descargar la información y solicitar la baja del negocio.

Los permisos de un rol rigen en los locales asignados a cada empleado. Los roles de contador y de encargado de local no son roles fijos: el dueño los crea con los permisos que necesite. En la fase 2 se agregan los permisos nuevos que esos roles requieran, como los reportes detallados.

## Requerimientos funcionales

### MVP: imprescindibles para lanzar

| ID | Módulo | La app debe permitir | Criterio de aceptación |
| --- | --- | --- | --- |
| RF-01 | Locales | Crear, editar y desactivar uno o varios locales (establecimientos) por negocio, con nombre, dirección, teléfono y código de establecimiento del SRI | No hay un máximo de locales; cada uno tiene su propio stock; el código del SRI es opcional; uno con historial se desactiva, no se borra, y solo si su stock es cero (regla 16) |
| RF-02 | Locales | Transferir productos entre locales | Resta en el origen y suma en el destino; el total del negocio no cambia |
| RF-03 | Locales | Registrar empleados con su nombre y correo electrónico, y asignarles un rol y locales | El dueño crea la cuenta del empleado sin invitación y le da una contraseña temporal; en su primer ingreso el empleado debe cambiarla y aceptar los términos (RF-46); la cuenta es única por correo en la plataforma y en el MVP pertenece a un solo negocio (el modelo ya separa la cuenta de su membresía en cada negocio, para la fase 2, RF-76); si el correo ya tiene cuenta en la plataforma, se rechaza y se avisa que ya está en uso, y quien cambió de empleador usa otro correo hasta la fase 2; el empleado solo ve sus locales asignados y solo puede hacer lo que permita su rol |
| RF-04 | Locales | Ver la lista del equipo y cambiar los locales de cada empleado | El dueño ve cada empleado con su estado (activo o desactivado) y sus locales, y puede cambiar los locales asignados; cada cambio queda en el registro de acciones (RF-43) |
| RF-05 | Locales | Crear, editar y desactivar los roles del negocio, eligiendo sus permisos de un catálogo | Cada negocio nace con los roles Dueño y Vendedor; el rol Dueño tiene todos los permisos y no se puede editar ni desactivar; el rol Vendedor viene con permisos iniciales y el dueño puede editarlo; el dueño crea roles propios (por ejemplo contador o bodeguero) marcando permisos del catálogo de la plataforma, que solo cambia con una nueva versión de la app; los permisos reservados al dueño no se pueden dar a otros roles; un rol con empleados se desactiva, no se borra; al cambiar los permisos de un rol, el cambio rige desde la siguiente acción de cada empleado; cada cambio queda en el registro de acciones (RF-43) |
| RF-06 | Locales | Asignar y cambiar el rol de cada empleado | Cada empleado tiene un solo rol por negocio; el dueño lo elige al crearlo (RF-03) y lo puede cambiar cuando quiera; el rol define qué puede hacer y los locales asignados definen dónde; el cambio rige desde la siguiente acción del empleado y queda en el registro de acciones (RF-43); un empleado sin rol no puede ingresar al negocio |
| RF-07 | Locales | Nombrar y quitar dueños del negocio | Un negocio puede tener varios dueños con los mismos permisos; el dueño promueve a un empleado a dueño o le quita ese rol asignándole otro; el negocio siempre conserva al menos un dueño, y el último no se puede quitar ni desactivar; cada cambio queda en el registro de acciones (RF-43) y se avisa por correo a los demás dueños |
| RF-08 | Base | Adaptar la app a un negocio con una sola persona | Mientras el dueño no agregue empleados, no se muestran los menús de equipo y roles y él actúa como dueño y vendedor sin elegir rol; los menús aparecen al agregar el primer empleado; las aprobaciones se omiten cuando la misma persona tiene los permisos de hacer y de aprobar; con un solo local no se pide elegir el local activo (RF-13); las funciones avanzadas (lotes y stock mínimo) siguen apagadas hasta que el usuario las active, salvo las que el tipo de negocio active por defecto (RF-40) |
| RF-09 | Locales | Desactivar a un empleado | El empleado pierde el acceso a ese negocio al instante y su historial se conserva; queda en el registro de acciones (RF-43) |
| RF-10 | Locales | Cerrar la sesión de un empleado en todos sus dispositivos | La sesión se cierra al instante; queda en el registro de acciones (RF-43) |
| RF-11 | Locales | Restablecer la contraseña de un empleado | El dueño asigna una nueva contraseña temporal solo después de verificar la identidad del empleado; la temporal caduca a los 7 días (RF-49) y el empleado debe cambiarla al ingresar; el restablecimiento queda registrado (RF-43) |
| RF-12 | Locales | Cambiar el correo de un empleado que perdió el acceso a su correo | El dueño lo cambia desde la app, sin soporte, solo si el correo nuevo no existe ya en la plataforma; se avisa al correo anterior; queda en el registro de acciones (RF-43) |
| RF-13 | Locales | Elegir el local activo antes de vender o mover stock | El local activo siempre está visible; si el usuario tiene un solo local, se elige automáticamente |
| RF-14 | Productos | Crear, consultar, editar y eliminar productos, con nombre, precio sin IVA, tarifa de IVA, costo, categoría, foto y código | El precio final se calcula con la tarifa de IVA vigente y se muestra junto al precio sin IVA; la eliminación es siempre lógica y solo se permite si el stock del producto es cero en todos los locales (si tiene stock, la app la bloquea y pide dejarlo en cero con una baja, una transferencia o un conteo): el producto se marca como eliminado, deja de aparecer en listas, búsqueda y ventas, y se conserva con su historial en el kárdex y en las ventas pasadas; editar el precio o el costo no altera las ventas pasadas; el costo del producto es solo el costo inicial del stock cargado por Excel y el valor sugerido al registrar entradas, y no es el costo promedio, que sale siempre del kárdex y no se edita; solo nombre y precio son obligatorios (si no se digita código, la app genera uno interno, que es su código principal, y se pueden agregar más códigos de barras, RF-18); la tarifa de IVA toma la habitual del negocio y se puede cambiar; el catálogo y el precio son comunes a todos los locales; sin el permiso de ver costos y utilidad, el campo de costo no se muestra |
| RF-15 | Productos | Crear, editar y desactivar categorías de un solo nivel, y asignar cada producto a una | La categoría es opcional; las categorías son comunes a todos los locales; se elige de una lista y se puede crear una nueva al momento de asignarla; una categoría con productos se desactiva, no se borra; la búsqueda, el panel y el historial de ventas se pueden filtrar por categoría |
| RF-16 | Productos | Elegir unidad de medida y usar cantidades decimales | Se puede vender 0,5 kg y el stock baja 0,5; la plataforma trae un catálogo común (unidad, kg, libra, litro, caja, docena y metro) y el negocio puede crear unidades propias con nombre y abreviatura, comunes a todos sus locales; una unidad usada se desactiva, no se borra |
| RF-17 | Productos | Definir presentaciones de un producto (caja, docena, paquete, quintal) con su equivalencia en la unidad base, para comprar y para vender | La presentación es opcional; la equivalencia es un número (por ejemplo, 1 quintal = 100 libras) y un producto puede tener varias; al registrar una entrada o una venta se elige la presentación y la app convierte la cantidad a la unidad base; el stock, el costo y el kárdex siempre se llevan en la unidad base; el precio de una presentación de venta es, por defecto, el precio de la unidad base por su equivalencia, y quien tenga el permiso de cambiar precios puede fijarle un precio propio sin IVA; cada presentación puede tener su propio código; cambiar una equivalencia o un precio solo afecta las operaciones futuras |
| RF-18 | Productos | Asignar uno o varios códigos de barras a cada producto o presentación | Cada ítem tiene un código principal y puede tener códigos adicionales (por ejemplo, el del fabricante y uno propio); cada código apunta a un único ítem y es único en el negocio, incluso frente a ítems eliminados o desactivados, y no se reutiliza; si el ítem no tiene código, la app le genera uno interno con formato corto alfanumérico (por ejemplo P000123), único en el negocio y apto para imprimirse como etiqueta en la fase 2 (RF-69) |
| RF-19 | Productos | Duplicar un producto para crear uno nuevo con los mismos datos | Copia nombre, categoría, unidad, tarifa de IVA, precio, foto, presentaciones y la configuración de lotes; no copia el stock, el kárdex ni los códigos (la app genera un código interno nuevo); el nombre se edita antes de guardar, por ejemplo para crear «Camiseta M roja» a partir de «Camiseta S roja»; requiere el permiso de crear y editar productos |
| RF-20 | Productos | Hacer la carga inicial de productos y stock con una plantilla de Excel: nombre, precio sin IVA, tarifa de IVA, costo, código principal, códigos adicionales, categoría, unidad, local, cantidad, lote y fecha de caducidad | La plantilla se descarga desde la app; muestra los errores por fila antes de guardar; el código principal es obligatorio en cada fila y es la clave que identifica al producto; los códigos adicionales son opcionales y se separan con comas; las cantidades van en la unidad base y las presentaciones se definen en la app, no en la plantilla; subir el mismo archivo dos veces no duplica productos ni stock; si un producto ya tiene stock inicial en ese local y lote, la fila se ignora y se marca «ya cargado» en el resultado, aunque la cantidad sea distinta (las diferencias se corrigen con un conteo); las columnas de lote y fecha de caducidad son opcionales y se dejan vacías en los productos que no las usan; si la categoría de una fila no existe, se crea sola y se avisa en el resultado |
| RF-21 | Productos | Hacer la carga inicial desde una computadora, abriendo la misma app en el navegador | Quien tiene el permiso de la carga inicial entra con su misma cuenta, descarga la plantilla, la sube y ve el resultado en la app |
| RF-22 | Productos | Buscar por nombre o por código, escribiéndolo o escaneándolo con la cámara o con un lector externo | El producto aparece en menos de 1 segundo con 2.000 ítems; los lectores USB o Bluetooth que escriben como teclado funcionan sin configuración |
| RF-23 | Productos | Escanear códigos de barras para vender, registrar entradas y hacer conteos | Al escanear en una venta, la línea toma el producto o la presentación a la que apunta el código (por ejemplo, el código de una caja agrega esa presentación) y escanear de nuevo suma una unidad; en una entrada se elige el producto o la presentación con el escaneo; en un conteo suma lo contado del ítem; funciona con la cámara y con lectores externos y avisa con sonido o vibración; si el código no existe, quien tenga permiso para crear productos puede crear uno con ese código ya cargado o asociarlo a uno existente, y los demás ven «código no encontrado»; si la cámara no está disponible, se puede digitar el código |
| RF-24 | Stock | Registrar entradas de mercadería con local, cantidad (en la unidad base o en una presentación, RF-17), costo y, solo si el producto lo usa, lote y, de forma opcional, caducidad | Aumenta el stock del local y recalcula el costo promedio; si el producto controla lotes y no se digita lote, la app crea uno automático con la fecha de entrada; quien no tiene el permiso de ver costos y utilidad no ve ni digita el costo, y la entrada se guarda sin costo |
| RF-25 | Stock | Completar el costo faltante de una entrada | Lo hace quien tiene el permiso de ver costos y utilidad; se registra como un ajuste de costo, un movimiento nuevo sin cantidad que queda en el kárdex y recalcula el costo promedio solo hacia adelante sobre las unidades de esa entrada que aún están en stock (regla 15); no modifica las ventas pasadas ni el movimiento original de la entrada; la app no avisa de las entradas pendientes: el kárdex las marca como «sin costo» y desde allí se completan |
| RF-26 | Stock | Dar de baja por daño, caducidad, robo o consumo propio | El motivo es obligatorio y queda en el kárdex |
| RF-27 | Stock | Consultar el kárdex de cada producto, por local o total | Muestra fecha, tipo, cantidad, costo, saldo, local, lote y usuario; sin el permiso de ver costos y utilidad no se muestran costos ni valores |
| RF-28 | Stock | Definir stock mínimo por local y recibir alertas | Avisa dentro de la app al llegar al mínimo y lista lo que hay que reponer; el aviso por correo llega en la fase 2 (RF-75) |
| RF-29 | Stock | Hacer conteos físicos por local, totales o por categoría | Compara lo contado con lo registrado, por lote si el producto lo usa, y ajusta tras la aprobación de quien tenga ese permiso; si quien hizo el conteo también tiene ese permiso, el ajuste se aplica con una sola confirmación |
| RF-30 | Stock | Controlar lotes y fechas de caducidad, por local, solo en los productos que lo necesiten | Su valor inicial depende del tipo de negocio (RF-40): activado en alimentos y cosméticos y apagado en los demás; el usuario lo puede cambiar en cada producto; con el control activo, la fecha de caducidad también es opcional y se puede dejar vacía; avisa dentro de la app 30 días antes de caducar, plazo que se puede cambiar, solo en los lotes con fecha; lista lo vencido y lo próximo a vencer en cada local |
| RF-31 | Ventas | Registrar una venta con uno o varios productos, con descuento opcional por línea (en porcentaje o en monto) y una forma de pago por venta, elegida del catálogo de la plataforma (RF-61) | Una venta de un producto toma 3 toques o menos y descuenta el stock del local; el pago dividido en varias formas de pago llega con la caja (RF-68); en cada línea se puede elegir la unidad base o una presentación (por ejemplo, un quintal), y el stock baja en unidades base; el descuento se aplica al precio sin IVA, y el IVA se calcula sobre el valor ya descontado |
| RF-32 | Ventas | Registrar devoluciones de clientes y a proveedores | El usuario decide si lo devuelto por el cliente vuelve al stock; si no vuelve, la app pide el motivo (por ejemplo, daño) y registra una baja de ese producto al costo de la venta original, para que la pérdida quede en el kárdex y en las mermas; en la devolución a proveedor y en las entradas (RF-24) el proveedor se anota como texto libre opcional, y se convierte en entidad en la fase 2 (RF-67) |
| RF-33 | Ventas | Anular una venta | Crea un documento de anulación vinculado a la venta, con su movimiento inverso; la venta original no se modifica y se muestra como «anulada»; las unidades vuelven al stock sin modificar el costo promedio vigente, y la utilidad de la venta anulada deja de contarse |
| RF-34 | Ventas | Ver un panel con ventas, utilidad, stock bajo y valor del inventario | Se filtra por local y fecha; los totales coinciden con los movimientos; quien no tiene el permiso de ver todas las ventas ve al entrar solo sus propias ventas del día, y quien no tiene el de ver costos y utilidad no ve costos, utilidad ni valor del inventario; todos tienen un acceso rápido a «Nueva venta» |
| RF-35 | Ventas | Consultar el historial de ventas y abrir el detalle de cada una | Se busca por fecha, local, vendedor o producto (sin el permiso de ver todas las ventas, solo se ven las propias); desde el detalle se puede devolver o anular según el permiso |
| RF-36 | Clientes | Crear, consultar, editar y desactivar los clientes de cada negocio, con nombre, tipo y número de identificación (cédula, RUC o pasaporte), correo, teléfono y dirección | Los clientes son propios de cada negocio y comunes a todos sus locales; solo el nombre es obligatorio; la identificación no puede repetirse dentro del negocio; un cliente con ventas se desactiva, no se borra; se busca por nombre o identificación; la venta puede asociarse a un cliente de forma opcional y, sin cliente, se registra como venta anónima; la ficha del cliente muestra su historial de ventas y devoluciones; crear, consultar y editar clientes es un permiso que trae el rol Vendedor, y desactivarlos es otro permiso que no trae |
| RF-37 | Ventas | Avisar que el registro de una venta no reemplaza la factura ni la nota de venta | El dueño lo acepta al entrar por primera vez y el aviso aparece en el detalle de cada venta |
| RF-38 | Impuestos | Administrar las tarifas de IVA: nombre, porcentaje y fecha desde la que rigen | Vienen precargadas las tarifas vigentes en Ecuador (incluidas 0 %, exento y no objeto); el administrador de la plataforma agrega o cambia tarifas cuando la ley cambia, sin publicar una nueva versión de la app; el dueño elige la tarifa habitual del negocio y la de cada producto entre las activas; un cambio rige solo para ventas nuevas desde su fecha, las ventas pasadas conservan la tarifa que tenían; una tarifa usada se desactiva, no se borra, y al desactivar una que ya no rige el administrador indica la tarifa que la reemplaza (regla 23); los cambios quedan registrados con fecha y usuario |
| RF-39 | Base | Completar la configuración del negocio dado de alta por el administrador: nombre comercial, tipo de negocio, tarifa de IVA habitual, régimen tributario, dirección, correo y teléfono | El dueño, tras su primer ingreso, solo confirma los datos precargados en el alta (RF-55) y puede completar el resto de la ficha después, sin que eso bloquee las ventas; registra su primer producto en menos de 5 minutos; el RUC, la razón social y el tipo de contribuyente se muestran pero los dueños no los pueden cambiar; cualquier dueño puede editar el resto de la ficha y cada cambio queda en el registro de acciones |
| RF-40 | Base | Ofrecer tipos de negocio con valores iniciales para los productos nuevos | El administrador fija el tipo del negocio en el alta (RF-55), de una lista, y cualquier dueño puede cambiarlo cuando quiera; cada tipo define si los productos nuevos controlan lotes y caducidad, las unidades y presentaciones sugeridas y las categorías típicas; vienen precargados alimentos y abarrotes (lotes y caducidad activados, unidades decimales), cosméticos y cuidado personal (lotes y caducidad activados), ropa, calzado y accesorios (producto simple, con la talla y el color en el nombre y la acción de duplicar producto, RF-19), ferretería y materiales (unidades decimales y presentación por caja), papelería y bazar (producto simple) y tienda mixta u otro (todo apagado); los valores se aplican solo a los productos nuevos y se pueden cambiar en cada producto; cambiar el tipo no modifica los productos existentes; el administrador agrega y edita los tipos sin publicar una nueva versión de la app |
| RF-41 | Base | Entregar el negocio con datos precargados y sugerencias para empezar | Los datos del alta (RUC, razón social, régimen, dirección y un primer local con el nombre del negocio) ya vienen cargados; al elegir el tipo de negocio (RF-40) se sugieren las categorías típicas de ese tipo que el dueño acepta, edita o descarta; vienen disponibles las unidades del catálogo de la plataforma (RF-16), la tarifa de IVA vigente y las formas de pago de la plataforma; ninguna sugerencia crea productos, stock ni movimientos en el kárdex |
| RF-42 | Base | Guiar el primer uso con un recorrido corto | Muestra tres pasos (agregar un producto, registrar una venta y ver el stock); se puede saltar y volver a abrir; no guarda datos de ejemplo en el kárdex |
| RF-43 | Base | Registrar quién hizo cada acción sensible | Son acciones sensibles: anular ventas, devoluciones, bajas, ajustes de conteo, cambios de precio y de costo, eliminar productos, y cambios de equipo, roles y configuración; cada registro guarda usuario, local, fecha y, cuando aplica, el valor anterior y el nuevo; el dueño puede filtrar por usuario, local y fecha |
| RF-44 | Base | Guardar cada operación en la nube al instante y ver los mismos datos en todos los dispositivos | Si la conexión se corta al guardar, la app avisa, conserva lo digitado y no duplica la venta al reintentar, porque cada operación lleva un identificador único generado en el dispositivo |
| RF-45 | Base | Descargar toda la información del negocio y solicitar su baja | Cualquier dueño descarga la información desde la app, sin pedir soporte; la baja del negocio solo la hace el administrador de la plataforma: el dueño la solicita desde la app y el administrador la atiende como un trámite de soporte con verificación de identidad (RF-60) y avisa a todos los dueños; el negocio se inactiva y sus datos se conservan, sin borrado real |
| RF-46 | Base | Iniciar sesión y aceptar los términos y la política de privacidad | No existe registro libre: el administrador registra al dueño (RF-55) y el dueño registra a sus empleados (RF-03); en el primer ingreso se cambia la contraseña temporal y se aceptan los términos; queda guardada la fecha y la versión de los términos aceptados |
| RF-47 | Base | Recuperar el acceso a la cuenta | El empleado que pierde su contraseña puede recuperarla de tres maneras: con un enlace enviado a su correo (RF-54), pidiéndosela al dueño (RF-11) o mediante una solicitud de soporte al administrador de la plataforma; el dueño solo la recupera por soporte; en soporte se verifica la identidad antes de actuar (RF-60) y se asigna una contraseña temporal que debe cambiarse en el siguiente ingreso; el administrador la recupera por correo (RF-59) |
| RF-48 | Plataforma | Dar al administrador de la plataforma un panel para ver los negocios registrados, dar soporte y suspender, reactivar o dar de baja negocios | El administrador nunca ve las ventas ni el stock de un negocio, ni siquiera con permiso del dueño: ayuda a los negocios solo con lo que ofrece su panel (cuentas, fichas, estados, trámites y catálogos); al entrar a un negocio suspendido o dado de baja, sus usuarios ven el mensaje «Negocio suspendido o dado de baja: comunícate con el administrador» con los datos de contacto, no pueden usar la app y sus datos se conservan, y el administrador puede reactivar el negocio; el administrador define los números de contacto y de WhatsApp de soporte, que se muestran en la app y en ese mensaje |
| RF-49 | Base | Exigir contraseñas seguras | La contraseña tiene al menos 8 caracteres y no puede ser una de las más comunes; una contraseña temporal caduca a los 7 días si no se usa |
| RF-50 | Base | Cambiar la propia contraseña | El usuario escribe su contraseña actual y la nueva, que cumple las reglas de contraseñas seguras (RF-49); se cierran sus otras sesiones y el cambio queda en el registro de ingresos (RF-53) |
| RF-51 | Base | Bloquear la cuenta tras varios intentos fallidos de ingreso | Tras 5 intentos fallidos la cuenta se bloquea 15 minutos y los dueños reciben un aviso |
| RF-52 | Base | Controlar las sesiones y los dispositivos de cada usuario | La sesión caduca tras 30 días sin uso; cada usuario ve sus dispositivos activos y puede cerrarlos |
| RF-53 | Base | Mostrar al dueño el registro de ingresos de su equipo | Muestra fecha, dispositivo e intentos fallidos de cada ingreso |
| RF-54 | Base | Enviar un enlace de recuperación de acceso por correo | El enlace llega al correo registrado, vale 1 hora y se usa una sola vez; lo usan los empleados (RF-47) y el administrador (RF-59) |
| RF-55 | Plataforma | Ser el único medio para registrar negocios: desde su panel, el administrador crea el negocio con su RUC, razón social, tipo de contribuyente (persona natural o sociedad) y régimen tributario, el tipo de negocio (RF-40), su primer local y la cuenta de su primer dueño con su correo electrónico y una contraseña temporal que se entrega al dueño | el RUC se valida con sus 13 dígitos, su terminación 001 y su dígito verificador; no puede repetirse entre negocios, ni siquiera frente a los suspendidos o dados de baja, y no se reutiliza nunca (un alta que nunca se completó no cuenta como negocio y libera su RUC); si el RUC ya existe, el alta se rechaza y muestra el nombre del negocio que lo tiene; si el correo ya tiene cuenta en la plataforma, como dueño o como empleado, el alta se rechaza y muestra a qué negocio pertenece (varios negocios por cuenta llegan en la fase 2, RF-76); en su primer ingreso el dueño cambia la contraseña temporal y acepta los términos (RF-46); el negocio nace con el plan gratuito; el administrador no tiene acceso a las ventas ni al stock del negocio (RF-48); el alta queda registrada con fecha y usuario |
| RF-56 | Plataforma | Buscar negocios por nombre, dueño o estado | El administrador encuentra un negocio desde su panel con cualquiera de esos filtros |
| RF-57 | Plataforma | Reemplazar a un dueño del negocio | Se usa cuando ningún dueño puede actuar o cuando una sociedad cambia de propietarios; en un negocio de persona natural solo corrige los datos del mismo titular (por ejemplo, correo o contraseña perdidos): un traspaso a otra persona exige crear un negocio nuevo con el RUC del nuevo titular; el administrador cambia los datos de ese dueño (nombre, correo y contraseña temporal) solo tras verificar los documentos del nuevo dueño (RF-60); el dueño anterior pierde el acceso al instante y se avisa a los demás dueños; el cambio queda registrado con fecha y usuario |
| RF-58 | Plataforma | Corregir el RUC, la razón social o el tipo de contribuyente de un negocio | Solo lo hace el administrador, tras verificar los documentos (RF-60); el nuevo RUC cumple las mismas validaciones y unicidad del alta; queda registrado con fecha, usuario y valor anterior, y se avisa a los dueños por correo |
| RF-59 | Plataforma | Proteger el acceso del administrador de la plataforma con verificación en dos pasos y registrar todas sus acciones sobre las cuentas | Habrá al menos dos administradores, creados directamente en la base de datos sin pantalla de registro, y cada uno puede restablecer el acceso del otro (contraseña y segundo factor) tras verificar su identidad; si pierde su contraseña, la recupera por un enlace enviado a su correo, que vale 1 hora y se usa una sola vez (RF-54); el ingreso al panel exige la contraseña y un código de un solo uso; quedan registrados con fecha y usuario las altas, suspensiones, reactivaciones, bajas, restablecimientos de contraseña, cambios de tarifas o planes, y cambios de los catálogos (formas de pago y tipos de negocio); el registro no se puede editar ni borrar |
| RF-60 | Plataforma | Atender las solicitudes de recuperación de acceso, de cambio de correo de un dueño y de cambio de dueño como un trámite de soporte, con verificación de identidad | Antes de asignar una contraseña temporal, el administrador verifica los datos y documentos del solicitante: cédula o RUC, correo registrado y datos del negocio; para un empleado, además confirma la solicitud con el dueño, salvo que el dueño mismo la restablezca (RF-11); en un cambio de dueño verifica además el documento que acredite el traspaso del negocio; si la verificación falla, se rechaza; la contraseña temporal se entrega por un medio distinto a la solicitud y caduca a los 7 días (RF-49); queda registrado quién verificó, qué verificó y cuándo, sin conservar copia de los documentos; el cambio de correo de un dueño sigue el mismo trámite y se avisa al correo anterior (el empleado cambia su correo por medio del dueño, RF-12); el solicitante recibe un aviso en su correo registrado |
| RF-61 | Plataforma | Administrar un catálogo de formas de pago para toda la plataforma | Viene con efectivo, transferencia y tarjeta; el administrador agrega, edita e inactiva formas de pago; aplica a todos los negocios; una forma usada se inactiva, no se borra; las ventas pasadas conservan la forma con la que se registraron |
| RF-62 | Plataforma | Asignar a cada negocio un plan y un estado (activo, suspendido o dado de baja) | En el MVP existe un solo plan, el gratuito, con control de inventario y sin límite de tiempo; el plan y el estado se ven en el panel; el modelo admite agregar planes y límites en la fase 2 sin cambiar los negocios existentes |

### Fase 2: crecer y cumplir

| ID | Módulo | La app debe permitir | Razón |
| --- | --- | --- | --- |
| RF-63 | Facturación | Emitir facturas electrónicas del SRI mediante un proveedor registrado, con envío inmediato, la tarifa de IVA de cada producto y los datos del cliente (RF-36), solo para negocios con plan de pago | Obligación de muchos clientes y hueco de la competencia |
| RF-64 | Ventas | Enviar un comprobante interno por WhatsApp o PDF | Debe indicar que no tiene validez tributaria |
| RF-65 | Ventas | Registrar ventas a crédito («fiado») con un saldo por cliente y abonos | Es muy común en tiendas pequeñas; requiere clientes (RF-36), un estado de cuenta por cliente y avisos de vencimiento; el MVP solo registra ventas pagadas |
| RF-66 | Reportes | Ver los productos más vendidos, sin rotación y las mermas; exportar a Excel | Ayuda a decidir qué comprar y qué rematar |
| RF-67 | Compras | Registrar proveedores y crear órdenes de compra desde el stock bajo | Convierte la alerta en un pedido |
| RF-68 | Caja | Abrir y cerrar caja con cuadre de efectivo | Detecta faltantes por turno |
| RF-69 | Productos | Imprimir etiquetas con código de barras | Útil para productos sin código propio; imprime el código interno alfanumérico (RF-18) |
| RF-70 | Productos | Vender combos o productos con componentes | Descuenta cada componente del stock |
| RF-71 | Plataforma | Optimizar la app para pantallas grandes: reportes, edición masiva y trabajo en computadora | El MVP ya incluye una PWA para dueños y vendedores que funciona en móvil y en computadora, y un panel web aparte para el administrador; esta fase mejora la experiencia de escritorio |
| RF-72 | Plataforma | Cobrar con planes mensuales y anuales, con límite de facturas electrónicas por plan | El administrador crea y edita planes (precio, periodo y límite de facturas); el dueño ve su consumo de facturas y contrata o cambia de plan; los negocios con plan gratuito conservan el control de inventario sin cambios y la facturación electrónica solo se habilita con un plan de pago; al agotar el límite o vencer el plan la app avisa y no corta el control de inventario; los pagos y vencimientos quedan registrados |
| RF-73 | Cuenta | Ofrecer verificación en dos pasos al dueño y roles de soporte con permisos distintos en el panel del administrador | Protege las cuentas con más poder; el soporte solo ve lo necesario para atender |
| RF-74 | Plataforma | Medir el uso de cada negocio en el panel del administrador: última actividad y ventas registradas por semana | Permite saber qué negocios usan la app y comprobar la meta de uso del piloto |
| RF-75 | Stock | Enviar alertas por correo electrónico de stock bajo y de productos próximos a vencer | Complementa los avisos dentro de la app |
| RF-76 | Cuenta | Administrar varios negocios con distinto RUC desde una misma cuenta | Dueños con más de un negocio; la cuenta pasa a admitir varias membresías, con un selector de negocio al ingresar, y cada negocio mantiene sus datos separados |
| RF-77 | Cuenta | Permitir que el dueño recupere su acceso con un enlace enviado a su correo registrado | Hoy el dueño solo recupera su acceso por soporte; se implementa si en el piloto eso resulta un problema, sobre todo en negocios de una sola persona; usa el mismo enlace de recuperación del MVP (1 hora y un solo uso) |

### Fase 3: escalar

| ID | Módulo | La app debe permitir | Razón |
| --- | --- | --- | --- |
| RF-78 | Ventas | Publicar un catálogo en línea con pedidos por WhatsApp | Evita vender en redes lo que ya no hay |
| RF-79 | Stock | Sugerir cuánto reponer según las ventas | Requiere varios meses de historial |
| RF-80 | Integración | Conectarse con sistemas contables y tiendas en línea | Reduce la doble digitación |
| RF-81 | Ventas | Leer códigos de balanza, con el peso o el precio incluido en el código | Permite vender productos pesados desde una balanza con etiqueta, sin digitar el peso |

## Reglas de negocio

El kárdex es la única fuente de verdad: el stock, el costo, las alertas y la utilidad se calculan a partir de sus movimientos.

```mermaid
flowchart LR
  subgraph E["Entradas: suman stock"]
    E1["Stock inicial o compra"]
    E2["Devolución de cliente"]
    E3["Transferencia recibida"]
    E4["Sobrante en conteo"]
    E5["Anulación de venta"]
  end
  subgraph S["Salidas: restan stock"]
    S1["Venta"]
    S2["Merma o consumo propio"]
    S3["Transferencia enviada"]
    S4["Devolución a proveedor"]
    S5["Faltante en conteo"]
  end
  K["Kárdex: local, fecha, usuario, motivo, cantidad y costo"]
  E --> K
  S --> K
  K --> R1["Stock por local"]
  K --> R2["Costo promedio"]
  K --> R3["Alertas de reposición"]
  K --> R4["Ventas y utilidad"]
```

1. **Movimientos inalterables.** Un error se corrige con un movimiento inverso, nunca borrando el original.
2. **Costo promedio ponderado.** Es el método inicial porque es fácil de explicar y la NIIF para PYMES lo acepta. Ejemplo: 10 unidades a USD 2 más 10 a USD 3 dan un costo de USD 2,50. El costo se lleva por producto y es único para todo el negocio, y el campo «costo» del producto solo sirve como costo inicial y valor sugerido, nunca como el promedio: los lotes solo controlan la caducidad y el orden de salida, no el costo.
3. **Utilidad congelada.** Cada venta guarda el precio y el costo de ese momento; un cambio posterior no altera ventas pasadas.
4. **Stock insuficiente.** La app avisa y no permite vender más de lo que hay en el local. El stock nunca queda en negativo; si el stock registrado no coincide con la realidad, se corrige con una entrada o un conteo físico.
5. **Ajuste por conteo.** Cada conteo guarda una hora de corte: se compara lo contado con lo que el kárdex registraba a esa hora, y las ventas hechas durante el conteo no crean diferencias falsas.
6. **Precio bajo el costo.** La app avisa antes de confirmar la venta.
7. **Inactivación, nunca eliminación real.** Ninguna información se borra de verdad (productos, categorías, locales, empleados, ventas ni cuentas): se inactiva y se conserva con su historial. Un producto solo se puede eliminar si su stock es cero en todos los locales; con stock, la app lo bloquea para evitar inconsistencias.
8. **Ventas simultáneas.** Si dos vendedores venden el mismo producto a la vez, el servidor procesa las ventas en orden; si el stock solo alcanza para una, la otra se rechaza con el aviso de stock insuficiente.
9. **Stock por local.** Cada movimiento pertenece a un local. El stock del negocio es la suma de sus locales.
10. **Transferencias.** Generan una salida y una entrada por la misma cantidad, al instante y sin que el destino confirme. El costo promedio es único para todo el negocio, así que no cambia.
11. **Carga inicial.** Cada cantidad del Excel entra al kárdex como «stock inicial», una sola vez por producto, local y lote. Después, el stock cambia solo con los demás movimientos.
12. **Precio e IVA.** El negocio define el precio sin IVA de cada producto. El precio final que paga el cliente se calcula con la tarifa de IVA vigente al vender, y cada venta guarda la tarifa aplicada. El descuento se resta al precio sin IVA de cada línea; el IVA se calcula sobre ese valor y se redondea al centavo por línea, y el total de la venta es la suma de las líneas ya redondeadas. Si el IVA cambia, el precio sin IVA se mantiene y el precio final se recalcula. La utilidad es el precio sin IVA, ya descontado, menos el costo. Un contador debe validar el cálculo para cada régimen, incluido el de negocio popular.
13. **Precio único.** Cada producto, y cada una de sus presentaciones, tiene el mismo precio en todos los locales del negocio.
14. **Devoluciones.** Las registra quien tenga el permiso de devoluciones; el dueño siempre lo tiene.
15. **Producto sin costo.** Se puede vender, pero su utilidad aparece como «no disponible» y no se suma al total. Una entrada sin costo suma las unidades al stock sin alterar el costo promedio, y mientras no se complete esas unidades se valoran al costo promedio vigente (si el producto nunca tuvo costo, no tienen valor y el promedio queda «no disponible»). El costo faltante lo completa quien tenga el permiso de ver costos y utilidad con un ajuste de costo, que es un movimiento nuevo sin cantidad y rige solo hacia adelante: se aplica a las unidades de esa entrada que aún están en stock, hasta su cantidad, y no cambia las ventas pasadas. Si el producto no tenía costo, el primer costo conocido pasa a ser el promedio y valora todas las unidades en stock.
16. **Cierre de un local.** Para desactivarlo, su stock debe quedar en cero: primero se transfiere, se da de baja o se corrige con un conteo.
17. **Primero lo que vence antes.** Al vender, la app toma sola el lote con la caducidad más cercana. Los lotes sin fecha van después de los que tienen fecha. El vendedor puede elegir otro lote.
18. **Producto vencido.** No se puede vender ni transferir. Solo se da de baja, se devuelve al proveedor o se corrige en un conteo. Un lote sin fecha de caducidad nunca se considera vencido.
19. **Lotes en los demás movimientos.** Una transferencia conserva el lote y la caducidad. Una devolución de cliente y la anulación de una venta regresan a su lote original.
20. **Venta con lotes.** La venta solo puede tomar lo disponible en los lotes del local; no existen ventas sin lote ni sobre lo registrado.
21. **Lotes y caducidad opcionales.** Ningún producto exige lote ni fecha de caducidad. El tipo de negocio fija si el control viene activado en los productos nuevos, el usuario lo puede cambiar en cada producto, y dentro de un lote la fecha puede quedar vacía. Los productos sin control de lotes se venden, transfieren y cuentan sin pedir esos datos.
22. **Categorías.** Son de un solo nivel y comunes a todo el negocio. Un producto sin categoría aparece como «Sin categoría». Desactivar una categoría no cambia los productos que ya la tienen ni su historial.
23. **Tarifas de IVA administrables.** Las tarifas no están fijas en el código: son datos con porcentaje y fecha de inicio. Al vender, se aplica la tarifa que rige ese día y se guarda en la venta (regla 12). Si una tarifa deja de regir, los productos que la usaban pasan a la tarifa que el administrador indicó como reemplazo; el precio sin IVA se mantiene, el precio final se recalcula y el dueño recibe un aviso.
24. **Presentaciones.** Una presentación es solo otra forma de digitar cantidades en entradas y ventas: el kárdex guarda siempre unidades base. En una entrada, el costo por unidad es el costo de la presentación dividido por su equivalencia; en una venta, el costo de la línea es la cantidad en unidades base por el costo promedio. El precio de una presentación puede ser propio; la utilidad se calcula con el precio realmente cobrado. Al vender una presentación, los lotes se descuentan en unidades base según la regla 17.
25. **Códigos de barras.** Un código identifica un único ítem vendible: un producto o una presentación. Al escanearlo, la app sabe qué ítem y qué cantidad base representa. Los códigos de un negocio no se repiten ni se reutilizan.
26. **Costo en devoluciones y anulaciones.** Anular una venta, o aceptar la devolución de un cliente cuando el usuario decide que vuelve al stock, devuelve las unidades al stock con el costo congelado de la venta original, sin modificar el costo promedio vigente. Si lo devuelto por el cliente no vuelve al stock, se registra una baja por el mismo costo. Una devolución a un proveedor sale del stock al costo promedio vigente.
27. **Fecha de los movimientos.** Todo movimiento lleva la fecha y la hora reales en que se registra; no se permite registrar con fecha pasada. Un olvido se corrige con un movimiento de hoy.
28. **Cantidades y dinero.** Las cantidades y los valores monetarios, incluido el costo promedio por unidad, se guardan con 2 decimales. Se acepta que fracciones muy pequeñas (por ejemplo 0,125 kg) se redondeen, y que el costo promedio y el valor del inventario puedan diferir en centavos (un producto de costo fraccionado, como USD 0,333 por unidad, se redondea a USD 0,33); si el piloto lo muestra como problema, se amplía la precisión.

## Decisiones de arquitectura

| # | Tema | Decisión |
| --- | --- | --- |
| 1 | Saldo | Una tabla de saldos por ítem, local y lote, actualizada en la misma transacción que el movimiento; una revisión nocturna la compara con la suma del kárdex |
| 2 | Ventas simultáneas | Descuento atómico: se descuenta solo si el saldo alcanza; si no, se rechaza esa venta con el aviso de stock insuficiente |
| 3 | Estructura | Cada venta, entrada, transferencia o conteo es un documento con líneas; cada línea genera uno o más movimientos (uno por lote) |
| 4 | Costo | Cada movimiento guarda cantidad y valor total, y el costo por unidad se deriva; el costo promedio es por producto y único para el negocio, y cada movimiento conserva el costo de ese momento |
| 5 | Costo en devoluciones | Ver la regla 26 |
| 6 | Inalterabilidad | La app solo puede insertar en las tablas del kárdex, sin permisos de modificar ni borrar; cada corrección es un movimiento nuevo que apunta al que revierte |
| 7 | Fechas | Solo la fecha real de registro (regla 27) |
| 8 | Reintentos | Cada documento lleva un identificador único generado en el dispositivo, único por negocio; si llega de nuevo, se devuelve el resultado original sin duplicar |
| 9 | Transferencias y conteos | Una transferencia son dos movimientos vinculados que se guardan juntos o no se guardan; el conteo guarda una hora de corte (regla 5) |
| 10 | Precisión | 2 decimales en cantidades y dinero (regla 28) |
| 11 | Zona horaria | El servidor guarda todo en UTC y la app muestra la hora de Ecuador continental (UTC-5) para todos los negocios; los negocios de Galápagos (UTC-6) verían las horas desfasadas una hora |
| 12 | Día calendario | «Hoy» y los cortes diarios del panel y los reportes se calculan como día calendario en esa zona; la fecha de caducidad se guarda como fecha sin hora y vence al terminar ese día |
| 13 | Aislamiento entre negocios | Un solo servidor de base de datos, con un esquema por servicio, un identificador de negocio en cada fila y un filtro obligatorio por negocio en el código de cada servicio (RNF-06); sin seguridad por fila en la base. Riesgo aceptado: un error de código podría mostrar datos de otro negocio, por lo que las pruebas de acceso cruzado son obligatorias |
| 14 | Acceso del administrador | El administrador no tiene acceso a las ventas ni al stock de ningún negocio y no existe un modo de soporte con acceso a esos datos; el panel solo ve y cambia cuentas, fichas, estados, trámites y catálogos, y ayuda a los negocios desde esas funciones; cada acción queda en el registro inalterable del administrador |
| 15 | Identificadores | Números secuenciales para negocios, productos y ventas; el identificador único de cada operación (decisión 8) se genera aparte en el dispositivo y no es la clave del registro |
| 16 | Restauración | Respaldo global de todo el servidor de base de datos, con todos sus esquemas (RNF-07); restaurar un solo negocio se haría extrayendo sus filas a mano cuando ocurra |
| 17 | Arquitectura del backend | Microservicios gruesos en Java sobre PostgreSQL: un gateway y cuatro servicios (identidad y acceso, plataforma, inventario y ventas, auditoría y notificaciones), con REST interno y eventos por bandeja de salida; el kárdex, las ventas, los locales y los clientes comparten servicio para que cada venta sea una sola transacción; el detalle está en [requerimientos-backend.md](requerimientos-backend.md) |
| 18 | Cliente de negocios | PWA en Angular y TypeScript, mobile first, 100 % en línea, sin datos del negocio guardados en el dispositivo y con sesión por cookie HttpOnly; el detalle está en [requerimientos-pwa.md](requerimientos-pwa.md) |
| 19 | Panel del administrador | Aplicación web de escritorio en Angular, aparte de la PWA, con dominio, cookie y sesiones propias, segundo factor obligatorio, sin service worker ni datos guardados en el equipo y con acceso de solo lectura a los datos de un negocio; el detalle está en [requerimientos-panel-admin.md](requerimientos-panel-admin.md) |
| 20 | Infraestructura | AWS en una región de Sudamérica (São Paulo): contenedores administrados (ECS Fargate), PostgreSQL administrado (RDS), RabbitMQ administrado (Amazon MQ), almacenamiento de objetos (S3 con CloudFront) y correo transaccional (SES); el detalle está en [requerimientos-backend.md](requerimientos-backend.md) |

## Requerimientos no funcionales

| ID | Atributo | Requerimiento | Cómo se verifica |
| --- | --- | --- | --- |
| RNF-01 | Facilidad de uso | Lenguaje cotidiano, sin términos contables en las pantallas de venta | 8 de 10 usuarios registran una venta sin ayuda |
| RNF-02 | Conectividad | Funciona con internet móvil lento y muestra con claridad cuando no hay conexión | Prueba con red 3G y con cortes durante una venta |
| RNF-03 | Rendimiento | Las pantallas principales abren en menos de 2 segundos en un Android de gama baja | Prueba con 2.000 productos y 50.000 movimientos |
| RNF-04 | Compatibilidad | Dos aplicaciones web: una PWA instalable para dueños y vendedores, en móvil y computadora, y un panel web aparte para el administrador de la plataforma, con su propio dominio y sus propias sesiones; Chrome en Android primero, iPhone (Safari) según la demanda | Prueba en los modelos y navegadores que usen los pilotos |
| RNF-05 | Seguridad | Datos cifrados en tránsito y en reposo; acceso por rol; cierre remoto de sesión | Revisión de seguridad antes del lanzamiento |
| RNF-06 | Aislamiento | Ningún negocio puede ver datos de otro | Pruebas automáticas de acceso cruzado |
| RNF-07 | Respaldo | Copia continua o cada hora; se pierde como máximo 1 hora de datos | Simulacro de restauración cada trimestre |
| RNF-08 | Disponibilidad | 99,5 % mensual en los servicios en la nube | Monitoreo continuo |
| RNF-09 | Privacidad | Pedir solo los datos necesarios, informar su uso, atender los derechos del titular y cumplir el plazo de 5 días para notificar vulneraciones | Revisión legal de la política, los contratos y el procedimiento de notificación |
| RNF-10 | Accesibilidad | Texto ampliable, buen contraste y botones de 48 px como mínimo (equivalente a 48 dp en Android) | Revisión de cada pantalla |
| RNF-11 | Consumo de datos | Fotos comprimidas antes de subirlas | Medición de un mes de uso típico |
| RNF-12 | Control de acceso | Cada acción se valida en el servidor según el rol y los permisos del usuario; la interfaz solo oculta opciones | Pruebas automáticas de permisos por rol, de acceso entre negocios y de elevación de privilegios |

## Fases y criterios de éxito

Cada fase empieza solo si la anterior cumple su condición de salida.

1. **Validación.** Entrevistar a 10 o 15 dueños de al menos tres tipos de negocio y probar un prototipo. *Salida:* el MVP confirmado o recortado con evidencia.
2. **MVP: locales, productos, stock, ventas y clientes.** Piloto con 10 a 20 negocios reales, algunos con más de un local. *Salida:* los negocios del piloto usan la app para vender y mover stock, según el seguimiento directo con cada dueño. La medición automática de uso queda para la fase 2.
3. **Fase 2: facturación, reportes, compras y caja.** Incluye los planes de pago (RF-72). *Salida:* negocios que pagan y renuevan.
4. **Fase 3: catálogo en línea, sugerencias de reposición e integraciones.**

En el piloto también conviene medir la diferencia entre el conteo físico y la app. La meta propuesta es menos del 5 % de los productos con diferencias al tercer mes.

## Decisiones pendientes

- [ ] ¿Qué sector irá primero en el piloto? El diseño es genérico para cualquier sector, así que solo afecta a quién se recluta; conviene elegir dos o tres tipos de negocio.
- [ ] ¿Qué proveedor de facturación electrónica registrado en el SRI se usará? Define el costo por factura y la integración.
- [ ] ¿Cuánto costará cada plan de la fase 2 y con qué medio de pago? Ya se decidió que habrá planes mensuales y anuales con límite de facturas.
- [ ] ¿Tendrá límites el plan gratuito (locales, empleados, productos)? Hoy no hay ninguno.
- [ ] Si el negocio solo se da de baja (se inactiva) y nunca se borra, ¿cumple el derecho de eliminación de la ley de datos personales? Debe confirmarlo un abogado.
- [ ] ¿Cómo se trata en la práctica el traspaso de un negocio de persona natural, cuyo RUC es del titular? Debe confirmarlo un contador.
- [ ] ¿Se revisa más adelante el acceso del administrador con credenciales completas (decisión 14) y la hora única de Ecuador continental (decisión 11) si hay negocios en Galápagos?
- [ ] ¿Se agregan variantes de talla y color (un producto con varios tamaños y colores) si el piloto con negocios de ropa muestra que duplicar productos es incómodo?
- [ ] ¿Qué presupuesto, equipo y fecha de lanzamiento hay? De eso depende si los 62 requerimientos caben en el MVP.

## Fuentes

- [INEC: Registro Estadístico de Empresas 2025](https://www.ecuadorencifras.gob.ec/documentos/web-inec/Estadisticas_Economicas/Registro_Empresas_Establecimientos/2025/Semestre_II/Principales_Resultados_REEM_2025.pdf)
- [INEC: indicadores de tecnología 2022–2025](https://www.ecuadorencifras.gob.ec/tecnologias-de-la-informacion-y-comunicacion-tic/)
- [Universidad Católica de Cuenca: inventario y ventas en Gualaceo](https://dspace.ucacue.edu.ec/bitstreams/c6cff844-4a1b-45ea-8871-5f1cdde469c7/download)
- [PUCE: control interno en la microempresa Electro Cime](https://repositorio.puce.edu.ec/bitstreams/b7e4cde0-9c00-4145-9a1a-514f392e7ed3/download)
- [Software Advice: ficha de Treinta](https://www.softwareadvice.co.uk/software/552153/Treinta)
- [Loyverse: funciones](https://loyverse.com/features)
- [Primicias: registro de proveedores de facturación electrónica](https://www.primicias.ec/economia/sri-facturacion-electronica-proveedores-contribuyentes-registro-comprobantes-129013/)
- [KCH FM: facturación en tiempo real y negocios populares](https://kchcomunicacion.com/2026/08/24/la-facturacion-electronica-ya-transmite-el-94-de-las-transacciones-en-tiempo-real/)
- [GlobalSuite: ley de protección de datos de Ecuador](https://www.globalsuitesolutions.com/es/claves-proyecto-ley-organica-proteccion-de-datos-personales-ecuador/)
- [Forvis Mazars: sección 13 de la NIIF para PYMES](https://www.forvismazars.com/uy/es/insights/nuestras-publicaciones/contabilidad-outsourcing/seccion-13-de-las-niif-para-pymes)

Consultados únicamente como resultado de búsqueda, sin abrir la página completa: la tienda de Apple (conteos de Treinta), el precio de Loyverse y la nota de Primicias sobre transmisión inmediata.
