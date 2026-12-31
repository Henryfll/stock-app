// Prueba de carga para preproducción con k6 (https://k6.io): `k6 run -e BASE=https://preprod.ejemplo.ec -e CORREO=... -e CLAVE=... [-e FORMA_PAGO=1] carga-k6.js`
// Objetivos de los requerimientos: ventas p95 < 300 ms, búsqueda p95 < 400 ms, con 2.000 productos y 50.000 movimientos.
// Antes: crea el negocio de prueba, cambia la contraseña temporal y carga los productos. No lo apuntes a producción.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { uuidv4 } from 'https://jslib.k6.io/k6-utils/1.4.0/index.js';

export const options = {
  scenarios: {
    ventas: { executor: 'constant-vus', exec: 'vender', vus: 8, duration: '5m' },
    consultas: { executor: 'constant-vus', exec: 'consultar', vus: 8, duration: '5m' },
  },
  thresholds: {
    'http_req_duration{tipo:venta}': ['p(95)<300'],
    'http_req_duration{tipo:busqueda}': ['p(95)<400'],
    http_req_failed: ['rate<0.01'],
  },
};

const BASE = __ENV.BASE;

export function setup() {
  const r = http.post(`${BASE}/api/v1/auth/login`, JSON.stringify({ correo: __ENV.CORREO, clave: __ENV.CLAVE }), { headers: { 'Content-Type': 'application/json' } });
  check(r, { 'ingreso correcto': (x) => x.status === 200 });
  const local = http.get(`${BASE}/api/v1/locales`).json()[0].id;
  const productos = http.get(`${BASE}/api/v1/productos?tamano=100`).json().items.map((p) => p.id);
  const formaPago = Number(__ENV.FORMA_PAGO || 1); // id de la forma de pago (1 = efectivo en la precarga)
  return { local, productos, formaPago };
}

export function vender(d) {
  const producto = d.productos[Math.floor(Math.random() * d.productos.length)];
  const cuerpo = { operacionId: uuidv4(), localId: d.local, formaPagoId: d.formaPago, lineas: [{ productoId: producto, cantidad: 1 }] };
  const r = http.post(`${BASE}/api/v1/ventas`, JSON.stringify(cuerpo), { headers: { 'Content-Type': 'application/json' }, tags: { tipo: 'venta' } });
  check(r, { 'venta registrada': (x) => x.status === 201 || x.status === 409 });
  sleep(0.2);
}

export function consultar(d) {
  http.get(`${BASE}/api/v1/productos?q=a&tamano=20`, { tags: { tipo: 'busqueda' } });
  http.get(`${BASE}/api/v1/stock/productos/${d.productos[0]}`, { tags: { tipo: 'stock' } });
  sleep(0.2);
}
