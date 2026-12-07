CREATE DATABASE lavanderia_bd;

CREATE ROLE rol_app NOLOGIN;
CREATE ROLE rol_auditor NOLOGIN;

CREATE USER user_app WITH PASSWORD 'userapp2026!';
GRANT rol_app TO user_app;

CREATE USER user_auditor WITH PASSWORD 'userauditor2026!';
GRANT rol_auditor TO user_auditor;