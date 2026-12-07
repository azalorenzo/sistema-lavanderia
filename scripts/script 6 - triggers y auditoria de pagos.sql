-- Ejecutar como postgres en lavanderia_bd después del script 5.
BEGIN;

CREATE TABLE IF NOT EXISTS lavanderia.bitacora_pago (
    id_bitacora bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id_pago integer NOT NULL,
    operacion text NOT NULL CHECK (operacion IN ('UPDATE', 'DELETE')),
    usuario name NOT NULL,
    fecha timestamptz NOT NULL DEFAULT clock_timestamp(),
    datos_anteriores jsonb NOT NULL,
    datos_nuevos jsonb
);

-- Rúbrica 6.1. BEFORE INSERT/UPDATE valida el pago completo con RAISE EXCEPTION.
-- Se aplica al crear un pago o al cambiar su importe o servicio asociado.
CREATE OR REPLACE FUNCTION lavanderia.validar_pago_completo()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    v_estado varchar;
    v_total numeric;
BEGIN
    SELECT estado, ROUND(total_servicio, 2)
    INTO v_estado, v_total
    FROM lavanderia.v_servicio_total
    WHERE id_servicio = NEW.id_servicio;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'El servicio % no existe.', NEW.id_servicio;
    END IF;

    IF v_estado = 'Cancelado' OR v_total <= 0 THEN
        RAISE EXCEPTION 'El servicio % está cancelado o no tiene cargos por cobrar.', NEW.id_servicio;
    END IF;

    IF NEW.monto IS DISTINCT FROM v_total THEN
        RAISE EXCEPTION 'El pago debe ser por el importe completo de %.', v_total;
    END IF;

    RETURN NEW;
END;
$$;

CREATE OR REPLACE TRIGGER validar_pago_completo
BEFORE INSERT OR UPDATE OF monto, id_servicio ON lavanderia.pago
FOR EACH ROW
EXECUTE FUNCTION lavanderia.validar_pago_completo();

-- Rúbrica 6.2. AFTER UPDATE/DELETE registra OLD, NEW, el usuario y la fecha.
-- La función escribe con permisos del dueño y registra al usuario de la conexión.
CREATE OR REPLACE FUNCTION lavanderia.auditar_pago()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO pg_catalog, pg_temp
AS $$
BEGIN
    INSERT INTO lavanderia.bitacora_pago (id_pago, operacion, usuario, datos_anteriores, datos_nuevos)
    VALUES (OLD.id_pago, TG_OP, SESSION_USER, to_jsonb(OLD),
            CASE WHEN TG_OP = 'UPDATE' THEN to_jsonb(NEW) END);

    RETURN NULL;
END;
$$;

CREATE OR REPLACE TRIGGER auditar_pago
AFTER UPDATE OR DELETE ON lavanderia.pago
FOR EACH ROW
EXECUTE FUNCTION lavanderia.auditar_pago();

-- Retirar los permisos heredados por la bitácora al crearla.
REVOKE ALL ON TABLE lavanderia.bitacora_pago FROM PUBLIC, rol_app, rol_auditor;
REVOKE ALL ON SEQUENCE lavanderia.bitacora_pago_id_bitacora_seq FROM PUBLIC, rol_app, rol_auditor;
GRANT SELECT ON TABLE lavanderia.bitacora_pago TO rol_auditor;
REVOKE EXECUTE ON FUNCTION lavanderia.validar_pago_completo(), lavanderia.auditar_pago() FROM PUBLIC;

COMMIT;

-- Consulta de la bitácora como user_auditor.
-- SELECT id_pago, operacion, usuario, fecha, datos_anteriores, datos_nuevos
-- FROM lavanderia.bitacora_pago ORDER BY id_bitacora DESC;

-- Verificación de permisos. Debe devolver true, false.
-- SELECT has_table_privilege('user_auditor', 'lavanderia.bitacora_pago', 'SELECT'),
--        has_table_privilege('user_app', 'lavanderia.bitacora_pago', 'INSERT,UPDATE,DELETE');
