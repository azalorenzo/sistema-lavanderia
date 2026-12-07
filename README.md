# Lavandería

El proyecto requiere **Java 25 (JDK 25)**.

## Cuentas de prueba

El script 4 crea estas cuentas para iniciar sesión en la aplicación.

| Rol | Usuario | Contraseña |
| --- | --- | --- |
| Gerente | `gerente.demo` | `h8vKZNtq61sx7ovd` |
| Empleado | `empleado.demo` | `6LFGseRCppTWnqe7` |

## Crear y cargar la base de datos

Ejecuta estos comandos desde la raíz del proyecto con el usuario `postgres`.

En una instalación nueva, el script 1 crea la base, los usuarios y los roles.

```powershell
psql -U postgres -d postgres -v ON_ERROR_STOP=1 -f "scripts/script 1 - base de datos, usuarios y roles.sql"
```

Si vas a recrear la base en la misma instancia y los usuarios y roles ya existen, ejecuta solo este comando en lugar del script 1.

```powershell
psql -U postgres -d postgres -v ON_ERROR_STOP=1 -c "CREATE DATABASE lavanderia_bd;"
```

Después, ejecuta los scripts 2, 3 y 4 en ese orden sobre `lavanderia_bd`.

```powershell
psql -U postgres -d lavanderia_bd -v ON_ERROR_STOP=1 -f "scripts/script 2 - esquema y permisos.sql"
psql -U postgres -d lavanderia_bd -v ON_ERROR_STOP=1 -f "scripts/script 3 - tablas y vista de totales.sql"
psql -U postgres -d lavanderia_bd -v ON_ERROR_STOP=1 -f "scripts/script 4 - datos de prueba.sql"
```

El script 4 es opcional y se ejecuta una sola vez sobre las tablas vacías.

Si usas pgAdmin, abre el Query Tool de `postgres` y ejecuta `CREATE DATABASE lavanderia_bd;` por separado. Ejecuta el resto del script 1 ahí mismo si faltan los usuarios y roles. Luego abre el Query Tool de `lavanderia_bd` y ejecuta los scripts 2, 3 y 4 en orden.
