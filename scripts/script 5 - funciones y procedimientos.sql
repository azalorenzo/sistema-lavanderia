-- Ejecutar como postgres en lavanderia_bd después de los scripts 2 y 3.
BEGIN;

-- Cada servicio admite como máximo un pago.
CREATE UNIQUE INDEX IF NOT EXISTS uq_pago_id_servicio ON lavanderia.pago (id_servicio);

-- Rúbrica 5.1. Función con parámetro y retorno.
-- Importe completo por cobrar en el detalle de un servicio.
CREATE OR REPLACE FUNCTION lavanderia.saldo_servicio(p_id_servicio integer)
RETURNS numeric
LANGUAGE plpgsql
STABLE
AS $$
DECLARE
    v_saldo numeric;
BEGIN
    SELECT CASE
               WHEN s.estado = 'Cancelado' OR p.id_pago IS NOT NULL THEN 0
               ELSE ROUND(s.total_servicio, 2)
           END
    INTO v_saldo
    FROM lavanderia.v_servicio_total s
    LEFT JOIN lavanderia.pago p ON p.id_servicio = s.id_servicio
    WHERE s.id_servicio = p_id_servicio;

    RETURN v_saldo;
END;
$$;

-- Rúbrica 5.2. Función que devuelve una tabla.
-- Entrega en una fila los tres indicadores de la pantalla Resumen.
CREATE OR REPLACE FUNCTION lavanderia.resumen_jornada()
RETURNS TABLE (
    servicios_abiertos bigint,
    maquinas_disponibles bigint,
    cobrado_hoy numeric
)
LANGUAGE plpgsql
STABLE
AS $$
BEGIN
    RETURN QUERY
    SELECT (SELECT COUNT(*) FROM lavanderia.servicio WHERE estado IN ('Pendiente', 'En proceso')),
           (SELECT COUNT(*) FROM lavanderia.maquina WHERE estado_operativo = 'Disponible'),
           (SELECT COALESCE(SUM(monto), 0)
            FROM lavanderia.pago
            WHERE DATE(fecha_pago AT TIME ZONE 'America/Mexico_City') =
                  DATE(CURRENT_TIMESTAMP AT TIME ZONE 'America/Mexico_City'));
END;
$$;

-- Rúbrica 5.3. Procedimiento almacenado funcional.
-- Finaliza un autoservicio, cierra sus ciclos y libera las máquinas que quedan libres.
CREATE OR REPLACE PROCEDURE lavanderia.finalizar_autoservicio(IN p_id_servicio integer)
LANGUAGE plpgsql
AS $$
DECLARE
    v_tipo varchar;
    v_estado varchar;
    v_maquina integer;
BEGIN
    SELECT tipo, estado INTO v_tipo, v_estado
    FROM lavanderia.servicio
    WHERE id_servicio = p_id_servicio
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'El servicio % no existe.', p_id_servicio;
    END IF;

    IF v_tipo <> 'Autoservicio' OR v_estado NOT IN ('En proceso', 'Listo') THEN
        RAISE EXCEPTION 'Solo se puede finalizar un autoservicio en proceso o listo.';
    END IF;

    FOR v_maquina IN
        SELECT m.id_maquina
        FROM lavanderia.maquina m
        WHERE EXISTS (
            SELECT 1 FROM lavanderia.servicio_maquina sm
            WHERE sm.id_servicio = p_id_servicio AND sm.id_maquina = m.id_maquina AND sm.fin IS NULL
        )
        ORDER BY m.id_maquina
        FOR UPDATE
    LOOP
        UPDATE lavanderia.servicio_maquina
        SET fin = CURRENT_TIMESTAMP
        WHERE id_servicio = p_id_servicio AND id_maquina = v_maquina AND fin IS NULL;

        UPDATE lavanderia.maquina
        SET estado_operativo = 'Disponible'
        WHERE id_maquina = v_maquina AND estado_operativo = 'En uso'
          AND NOT EXISTS (
              SELECT 1 FROM lavanderia.servicio_maquina
              WHERE id_maquina = v_maquina AND fin IS NULL
          );
    END LOOP;

    UPDATE lavanderia.servicio
    SET estado = 'Entregado', fecha_entrega = CURRENT_TIMESTAMP
    WHERE id_servicio = p_id_servicio;
END;
$$;

-- Rúbrica 5.4. Procedimiento almacenado con validaciones y excepciones.
-- Registra el pago completo posterior de un encargo. La base calcula el importe.
CREATE OR REPLACE PROCEDURE lavanderia.registrar_pago_encargo(
    IN p_id_servicio integer,
    IN p_metodo text,
    OUT p_id_pago integer
)
LANGUAGE plpgsql
AS $$
DECLARE
    v_tipo varchar;
    v_estado varchar;
    v_id_cliente integer;
    v_importe numeric;
BEGIN
    IF p_metodo IS NULL OR p_metodo NOT IN ('Efectivo', 'Tarjeta', 'Transferencia') THEN
        RAISE EXCEPTION 'Selecciona Efectivo, Tarjeta o Transferencia.';
    END IF;

    SELECT tipo, estado, id_cliente INTO v_tipo, v_estado, v_id_cliente
    FROM lavanderia.servicio
    WHERE id_servicio = p_id_servicio
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'El servicio % no existe.', p_id_servicio;
    END IF;

    IF v_tipo <> 'Por encargo' THEN
        RAISE EXCEPTION 'El autoservicio se cobra al registrarlo.';
    END IF;

    IF v_estado = 'Cancelado' THEN
        RAISE EXCEPTION 'No se puede cobrar un servicio cancelado.';
    END IF;

    IF EXISTS (SELECT 1 FROM lavanderia.pago WHERE id_servicio = p_id_servicio) THEN
        RAISE EXCEPTION 'El servicio % ya tiene un pago.', p_id_servicio;
    END IF;

    v_importe := lavanderia.saldo_servicio(p_id_servicio);
    IF v_importe <= 0 OR v_importe > 99999999.99 THEN
        RAISE EXCEPTION 'El servicio no tiene un importe válido para cobrar.';
    END IF;

    INSERT INTO lavanderia.pago (id_servicio, id_cliente, monto, metodo_pago)
    VALUES (p_id_servicio, v_id_cliente, v_importe, p_metodo)
    RETURNING id_pago INTO p_id_pago;
END;
$$;

REVOKE EXECUTE ON FUNCTION lavanderia.saldo_servicio(integer), lavanderia.resumen_jornada() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION lavanderia.saldo_servicio(integer), lavanderia.resumen_jornada() TO rol_app, rol_auditor;

REVOKE EXECUTE ON PROCEDURE lavanderia.finalizar_autoservicio(integer), lavanderia.registrar_pago_encargo(integer, text) FROM PUBLIC;
GRANT EXECUTE ON PROCEDURE lavanderia.finalizar_autoservicio(integer), lavanderia.registrar_pago_encargo(integer, text) TO rol_app;

COMMIT;