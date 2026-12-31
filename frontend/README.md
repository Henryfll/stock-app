# Frontend (Angular 22)

Espacio de trabajo con la PWA de dueños y empleados (`projects/pwa`). El panel del administrador (`projects/admin`) y la biblioteca de interfaz compartida (`projects/ui`) se agregarán cuando se construyan.

```bash
cd frontend
npm install
npm run api          # genera el cliente de API desde ../backend/contratos/openapi (projects/api-client, no se edita a mano)
npx ng serve pwa     # http://localhost:4200, con /api hacia el gateway en localhost:8080 (projects/pwa/proxy.conf.json)
npx ng test pwa --watch=false
npx ng build pwa     # producción, con service worker y presupuesto de tamaño
```

## Estado

Hecho: núcleo (dinero y cantidades con `decimal.js`, errores del API por código, interceptores de credenciales / anti-CSRF / versión / correlación, sesión con señales, directiva `*puede`, guardas), acceso (ingreso, primer ingreso con contraseña y términos, recuperación y restablecer, negocio bloqueado), estructura con navegación inferior/lateral, manifiesto e íconos, service worker solo de la cáscara (`/api` nunca se guarda en caché).

Hecho también: venta (buscar, escanear, descuentos, cobro idempotente, cliente opcional), lista y formulario de productos, stock del local, entradas y bajas de inventario, historial de ventas con detalle y anulación, transferencias entre locales, conteos de inventario (contar, enviar, aprobar), devoluciones de clientes, clientes (lista, formulario, compras, desactivar), panel de cifras con lotes por vencer, categorías (con creación desde el producto) y foto del producto (con reducción en el dispositivo).

Sin hacer todavía (FE-xx del documento de requerimientos): devoluciones a proveedores, transferencias, conteos, presentaciones de productos, equipo, configuración, escaneo, fotos, borradores, recorrido guiado, selector de local, ESLint, Playwright y axe, Lighthouse en integración continua, CSP y cabeceras de seguridad del despliegue.

## Notas

- Esta PWA solo se ha probado con pruebas unitarias y de componentes (Vitest) y con la compilación de producción; **no se ha corrido contra el backend real** ni en un navegador.
- El cliente de API se genera en una carpeta por contrato (`gateway-auth`, `identidad-negocio`, `plataforma-negocio`, `inventario-negocio`, `auditoria-negocio`); cuando el backend cambia un contrato hay que volver a correr `npm run api`.
- El API envía dinero y cantidades como **números JSON**, no como cadenas (el documento de requerimientos decía cadenas). Caben sin pérdida porque las columnas son de 14 dígitos; `Dinero` y `Cantidad` los leen por texto y calculan en decimal exacto.
