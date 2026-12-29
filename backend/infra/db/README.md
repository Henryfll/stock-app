# Base de datos local

`docker-compose up` ejecuta `01-esquemas-y-roles.sql` al crear la base. Los permisos de las tablas de kárdex
(solo INSERT y SELECT) y los disparadores que rechazan UPDATE/DELETE se agregan en las migraciones del
servicio `inventario-ventas` (hito 6), porque dependen de que las tablas existan.
