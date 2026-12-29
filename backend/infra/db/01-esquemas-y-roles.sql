-- Desarrollo local: un servidor PostgreSQL, un esquema por servicio y dos roles por servicio.
--   <svc>_migraciones: dueño del esquema; solo lo usa Flyway.
--   <svc>_app:         solo DML sobre su esquema; nunca DDL ni acceso a otros esquemas.
-- Las claves de abajo son solo para desarrollo. En AWS se crean con Secrets Manager.
-- Ejecutar como superusuario en la base `stockapp`.

DO $$
DECLARE
    svc text;
    esquema text;
BEGIN
    FOR svc, esquema IN VALUES ('identidad', 'identidad'), ('plataforma', 'plataforma'),
                               ('inventario', 'inventario'), ('auditoria', 'auditoria')
    LOOP
        EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', svc || '_migraciones', svc || '_migraciones');
        EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', svc || '_app', svc || '_app');
        EXECUTE format('CREATE SCHEMA %I AUTHORIZATION %I', esquema, svc || '_migraciones');
        EXECUTE format('REVOKE ALL ON SCHEMA %I FROM PUBLIC', esquema);
        EXECUTE format('GRANT USAGE ON SCHEMA %I TO %I', esquema, svc || '_app');
        -- Lo que cree el rol de migraciones queda disponible para el rol de aplicación, y solo para DML.
        EXECUTE format('ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA %I GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO %I',
                       svc || '_migraciones', esquema, svc || '_app');
        EXECUTE format('ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA %I GRANT USAGE, SELECT ON SEQUENCES TO %I',
                       svc || '_migraciones', esquema, svc || '_app');
    END LOOP;
END $$;

-- Búsqueda de texto por similitud (BE-44): la extensión la instala el superusuario; los roles de migraciones
-- solo necesitan ver el esquema public para usar sus clases de operador en los índices.
CREATE EXTENSION IF NOT EXISTS pg_trgm;

REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO inventario_migraciones;
