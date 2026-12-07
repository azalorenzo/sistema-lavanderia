-- Revocar permisos por defecto al grupo PUBLIC
REVOKE ALL ON DATABASE lavanderia_bd FROM PUBLIC;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
-- Permitir conexión a la BD únicamente a los roles autorizados
GRANT CONNECT ON DATABASE lavanderia_bd TO rol_app, rol_auditor;

-- Crear el esquema dedicado 'lavanderia'
CREATE SCHEMA lavanderia AUTHORIZATION postgres;

-- Configurar el search_path
ALTER ROLE user_app SET search_path TO lavanderia;
ALTER ROLE user_auditor SET search_path TO lavanderia;

-- Permitir acceso al esquema 'lavanderia'
GRANT USAGE ON SCHEMA lavanderia TO rol_app, rol_auditor;

-- Privilegios automáticos para las tablas, vistas y secuencias
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA lavanderia GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO rol_app;

ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA lavanderia GRANT USAGE, SELECT ON SEQUENCES TO rol_app;

ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA lavanderia GRANT SELECT ON TABLES TO rol_auditor;