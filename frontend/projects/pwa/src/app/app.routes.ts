import { Routes } from '@angular/router';
import {
  guardaDeApp,
  guardaDeBloqueo,
  guardaDeInvitado,
  guardaDePrimerIngreso,
  exigirPermiso,
} from './nucleo/guardas';

/** Cada función se carga de forma diferida (sección 3.1). */
export const routes: Routes = [
  {
    path: 'ingreso',
    canActivate: [guardaDeInvitado],
    loadComponent: () => import('./funciones/acceso/ingreso').then((m) => m.Ingreso),
    title: 'Ingresar',
  },
  {
    path: 'recuperar',
    canActivate: [guardaDeInvitado],
    loadComponent: () => import('./funciones/acceso/recuperacion').then((m) => m.Recuperar),
    title: 'Recuperar acceso',
  },
  {
    path: 'restablecer',
    loadComponent: () => import('./funciones/acceso/recuperacion').then((m) => m.Restablecer),
    title: 'Contraseña nueva',
  },
  {
    path: 'primer-ingreso',
    canActivate: [guardaDePrimerIngreso],
    loadComponent: () => import('./funciones/acceso/primer-ingreso').then((m) => m.PrimerIngreso),
    title: 'Antes de empezar',
  },
  {
    path: 'bloqueado',
    canActivate: [guardaDeBloqueo],
    loadComponent: () => import('./funciones/acceso/bloqueado').then((m) => m.Bloqueado),
    title: 'Negocio no disponible',
  },
  {
    path: '',
    canActivate: [guardaDeApp],
    loadComponent: () => import('./funciones/panel/estructura').then((m) => m.Estructura),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'panel' },
      {
        path: 'productos',
        canActivate: [exigirPermiso('VER_STOCK')],
        loadComponent: () => import('./funciones/productos/lista').then((m) => m.Productos),
        title: 'Productos',
      },
      {
        path: 'productos/nuevo',
        canActivate: [exigirPermiso('GESTIONAR_PRODUCTOS')],
        loadComponent: () =>
          import('./funciones/productos/formulario').then((m) => m.ProductoFormulario),
        title: 'Nuevo producto',
      },
      {
        path: 'productos/:id',
        canActivate: [exigirPermiso('GESTIONAR_PRODUCTOS')],
        loadComponent: () =>
          import('./funciones/productos/formulario').then((m) => m.ProductoFormulario),
        title: 'Editar producto',
      },
      {
        path: 'categorias',
        canActivate: [exigirPermiso('ADMINISTRAR_CATEGORIAS')],
        loadComponent: () => import('./funciones/categorias/categorias').then((m) => m.Categorias),
        title: 'Categorías',
      },
      {
        path: 'stock',
        canActivate: [exigirPermiso('VER_STOCK')],
        loadComponent: () => import('./funciones/stock/stock').then((m) => m.Stock),
        title: 'Stock',
      },
      {
        path: 'entradas',
        canActivate: [exigirPermiso('REGISTRAR_ENTRADAS')],
        data: { tipo: 'entrada' },
        loadComponent: () => import('./funciones/inventario/movimiento').then((m) => m.Movimiento),
        title: 'Registrar entrada',
      },
      {
        path: 'bajas',
        canActivate: [exigirPermiso('DAR_DE_BAJA')],
        data: { tipo: 'baja' },
        loadComponent: () => import('./funciones/inventario/movimiento').then((m) => m.Movimiento),
        title: 'Dar de baja',
      },
      {
        path: 'ventas',
        canActivate: [exigirPermiso('REGISTRAR_VENTAS')],
        loadComponent: () => import('./funciones/historial/lista').then((m) => m.Historial),
        title: 'Ventas',
      },
      {
        path: 'ventas/:id/devolver',
        canActivate: [exigirPermiso('REGISTRAR_DEVOLUCIONES')],
        loadComponent: () =>
          import('./funciones/historial/devolucion').then((m) => m.DevolucionCliente),
        title: 'Devolución',
      },
      {
        path: 'clientes',
        canActivate: [exigirPermiso('GESTIONAR_CLIENTES')],
        loadComponent: () => import('./funciones/clientes/lista').then((m) => m.Clientes),
        title: 'Clientes',
      },
      {
        path: 'clientes/nuevo',
        canActivate: [exigirPermiso('GESTIONAR_CLIENTES')],
        loadComponent: () =>
          import('./funciones/clientes/formulario').then((m) => m.ClienteFormulario),
        title: 'Nuevo cliente',
      },
      {
        path: 'clientes/:id',
        canActivate: [exigirPermiso('GESTIONAR_CLIENTES')],
        loadComponent: () =>
          import('./funciones/clientes/formulario').then((m) => m.ClienteFormulario),
        title: 'Cliente',
      },
      {
        path: 'ventas/:id',
        canActivate: [exigirPermiso('REGISTRAR_VENTAS')],
        loadComponent: () => import('./funciones/historial/detalle').then((m) => m.VentaDetalle),
        title: 'Venta',
      },
      {
        path: 'transferencias',
        canActivate: [exigirPermiso('TRANSFERIR')],
        data: { tipo: 'transferencia' },
        loadComponent: () => import('./funciones/inventario/movimiento').then((m) => m.Movimiento),
        title: 'Transferir a otro local',
      },
      {
        path: 'conteos',
        canActivate: [exigirPermiso('HACER_CONTEOS')],
        loadComponent: () => import('./funciones/conteos/lista').then((m) => m.Conteos),
        title: 'Conteos',
      },
      {
        path: 'conteos/:id',
        canActivate: [exigirPermiso('HACER_CONTEOS')],
        loadComponent: () => import('./funciones/conteos/detalle').then((m) => m.ConteoDetalle),
        title: 'Conteo',
      },
      {
        path: 'vender',
        canActivate: [exigirPermiso('REGISTRAR_VENTAS')],
        loadComponent: () => import('./funciones/venta/venta').then((m) => m.Venta),
        title: 'Nueva venta',
      },
      {
        path: 'panel',
        loadComponent: () => import('./funciones/panel/panel').then((m) => m.Panel),
        title: 'Panel',
      },
    ],
  },
  { path: '**', redirectTo: '' },
];
