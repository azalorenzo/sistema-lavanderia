package com.tdbd.lavanderia.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

@Service
public class lavanderiaService {
    private static final BigDecimal MONTO_MAXIMO = new BigDecimal("99999999.99");
    private static final BigDecimal CANTIDAD_MAXIMA = new BigDecimal("999999.99");
    public static final List<String> METODOS_PAGO = List.of("Efectivo", "Tarjeta", "Transferencia");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<Map<String, Object>> obtenerProductos(){
        String sql = "SELECT * FROM lavanderia.cliente LIMIT ?";
        return jdbcTemplate.queryForList(sql, 10);
    }

    // Rúbrica 4.1. UNION ALL reúne los cargos de máquinas y productos para calcular el importe por servicio.
    public List<Map<String, Object>> obtenerServicios() {
        String sql = """
                SELECT s.id_servicio, CONCAT_WS(' ', c.nombre, c.apellidos) AS cliente,
                       s.tipo, s.estado, s.observaciones, s.fecha_entrega,
                       COALESCE(cargos.total, 0) AS total
                FROM lavanderia.servicio s
                LEFT JOIN lavanderia.cliente c ON c.id_cliente = s.id_cliente
                LEFT JOIN (
                    SELECT id_servicio, 'Autoservicio' AS tipo, SUM(tarifa_aplicada) AS total
                    FROM lavanderia.servicio_maquina
                    GROUP BY id_servicio
                    UNION ALL
                    SELECT id_servicio, 'Por encargo', SUM(cantidad * precio_aplicado)
                    FROM lavanderia.servicio_producto
                    GROUP BY id_servicio
                ) AS cargos ON cargos.id_servicio = s.id_servicio AND cargos.tipo = s.tipo
                ORDER BY s.id_servicio DESC
                """;
        return jdbcTemplate.queryForList(sql);
    }

    public List<Map<String, Object>> obtenerClientes() {
        String sql = """
                SELECT id_cliente, nombre, apellidos, correo
                FROM lavanderia.cliente
                ORDER BY apellidos, nombre, id_cliente
                """;
        return jdbcTemplate.queryForList(sql);
    }

    // Rúbrica 4.2. INTERSECT encuentra clientes con autoservicio y servicio por encargo.
    public List<Map<String, Object>> obtenerClientesConAmbosTipos() {
        String sql = """
                SELECT c.id_cliente, c.nombre, c.apellidos, c.correo
                FROM lavanderia.cliente c
                JOIN (
                    SELECT id_cliente
                    FROM lavanderia.servicio
                    WHERE tipo = ? AND estado <> ? AND id_cliente IS NOT NULL
                    INTERSECT
                    SELECT id_cliente
                    FROM lavanderia.servicio
                    WHERE tipo = ? AND estado <> ? AND id_cliente IS NOT NULL
                ) AS clientes_con_ambos ON clientes_con_ambos.id_cliente = c.id_cliente
                ORDER BY c.apellidos, c.nombre, c.id_cliente
                """;
        return jdbcTemplate.queryForList(sql, "Autoservicio", "Cancelado", "Por encargo", "Cancelado");
    }

    // Rúbrica 4.2. INTERSECT encuentra los encargos listos que ya tienen un pago registrado.
    public List<Map<String, Object>> obtenerEncargosListosPagados() {
        String sql = """
                SELECT s.id_servicio, CONCAT_WS(' ', c.nombre, c.apellidos) AS cliente,
                       s.tipo, s.estado, p.monto AS total, TRUE AS pagado
                FROM lavanderia.servicio s
                JOIN (
                    SELECT id_servicio
                    FROM lavanderia.servicio
                    WHERE tipo = ? AND estado = ?
                    INTERSECT
                    SELECT id_servicio
                    FROM lavanderia.pago
                ) AS listos_pagados ON listos_pagados.id_servicio = s.id_servicio
                JOIN lavanderia.pago p ON p.id_servicio = s.id_servicio
                LEFT JOIN lavanderia.cliente c ON c.id_cliente = s.id_cliente
                ORDER BY s.id_servicio DESC
                """;
        return jdbcTemplate.queryForList(sql, "Por encargo", "Listo");
    }

    public List<Map<String, Object>> obtenerPagosDeHoy() {
        String sql = """
                SELECT p.id_pago, p.id_servicio, p.metodo_pago, p.monto, p.fecha_pago
                FROM lavanderia.pago p
                WHERE DATE(p.fecha_pago AT TIME ZONE 'America/Mexico_City') =
                      DATE(CURRENT_TIMESTAMP AT TIME ZONE 'America/Mexico_City')
                ORDER BY p.fecha_pago DESC, p.id_pago DESC
                """;
        return jdbcTemplate.queryForList(sql);
    }

    // Rúbrica 4.3. EXCEPT identifica servicios no cancelados que aún no tienen un pago registrado.
    public List<Map<String, Object>> obtenerServiciosSinPago() {
        String sql = """
                SELECT s.id_servicio, s.tipo, s.estado
                FROM lavanderia.servicio s
                JOIN (
                    SELECT id_servicio
                    FROM lavanderia.servicio
                    WHERE estado <> ?
                    EXCEPT
                    SELECT id_servicio
                    FROM lavanderia.pago
                ) AS servicios_sin_pago ON servicios_sin_pago.id_servicio = s.id_servicio
                ORDER BY s.id_servicio DESC
                """;
        return jdbcTemplate.queryForList(sql, "Cancelado");
    }

    // Rúbrica 5.1. El detalle lee el importe por cobrar calculado en PostgreSQL.
    public Map<String, Object> obtenerDetalleConSaldo(int id) {
        var filas = jdbcTemplate.queryForList("""
                SELECT s.id_servicio, s.tipo, s.estado, s.fecha_entrega, s.observaciones,
                       CONCAT_WS(' ', c.nombre, c.apellidos) AS cliente,
                       CONCAT_WS(' ', e.nombre, e.apellidos) AS empleado,
                       ROUND(s.total_servicio, 2) AS total,
                       lavanderia.saldo_servicio(s.id_servicio) AS saldo,
                       p.id_pago IS NOT NULL AS pagado, p.metodo_pago
                FROM lavanderia.v_servicio_total s
                LEFT JOIN lavanderia.cliente c ON c.id_cliente = s.id_cliente
                LEFT JOIN lavanderia.empleado e ON e.id_empleado = s.id_empleado
                LEFT JOIN lavanderia.pago p ON p.id_servicio = s.id_servicio
                WHERE s.id_servicio = ?
                """, id);
        if (filas.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró el servicio.");
        }
        return filas.getFirst();
    }

    // Rúbrica 5.2. PostgreSQL entrega los indicadores de la pantalla Resumen.
    public Map<String, Object> obtenerResumenJornada() {
        return jdbcTemplate.queryForMap("SELECT * FROM lavanderia.resumen_jornada()");
    }

    // Rúbrica 5.3. El procedimiento cierra el ciclo y libera su máquina.
    public void finalizarAutoservicio(int id) {
        try {
            jdbcTemplate.update("CALL lavanderia.finalizar_autoservicio(?)", id);
        } catch (DataAccessException error) {
            throw traducirErrorDeOperacion(error);
        }
    }

    // Rúbrica 5.4. PostgreSQL valida el encargo y registra su pago completo.
    public int registrarPagoEncargo(int id, String metodo) {
        try {
            return jdbcTemplate.queryForObject(
                    "CALL lavanderia.registrar_pago_encargo(?, ?, NULL)", Integer.class, id, metodo);
        } catch (DataAccessException error) {
            throw traducirErrorDeOperacion(error);
        }
    }

    // Rúbrica 6.1. El INSERT activa la validación del pago completo.
    void registrarPagoDeAutoservicio(int id, Integer cliente, String metodo, BigDecimal importe) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO lavanderia.pago (id_servicio, id_cliente, metodo_pago, monto)
                    VALUES (?, ?, ?, ?)
                    """, id, cliente, metodo, importe);
        } catch (DataAccessException error) {
            throw traducirErrorDeOperacion(error);
        }
    }

    // Rúbrica 6.2. La corrección antes de la entrega queda registrada en la bitácora.
    @Transactional
    public boolean corregirMetodoPago(int id, String metodo) {
        validarMetodoPago(metodo);
        try {
            var servicio = buscarFila("SELECT estado FROM lavanderia.servicio WHERE id_servicio = ? FOR UPDATE",
                    id, "No se encontró el servicio.");
            if ("Entregado".equals(servicio.get("estado"))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "No se puede corregir el método de pago de un servicio entregado.");
            }
            return jdbcTemplate.update("""
                    UPDATE lavanderia.pago SET metodo_pago = ?
                    WHERE id_servicio = ? AND metodo_pago IS DISTINCT FROM ?
                    """, metodo, id, metodo) > 0;
        } catch (DataAccessException error) {
            throw traducirErrorDeOperacion(error);
        }
    }

    void validarMetodoPago(String metodo) {
        if (metodo == null || !METODOS_PAGO.contains(metodo)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un método de pago.");
        }
    }

    // Rúbrica 7.2. Guarda al cliente y usa SAVEPOINT para deshacer solo el servicio si falla.
    @Transactional
    public ResultadoRegistro registrarServicio(Integer cliente, ClienteNuevo clienteNuevo, DatosServicio datos) {
        if (clienteNuevo == null) {
            return new ResultadoRegistro(cliente, crearServicio(cliente, datos), null);
        }

        int clienteCreado = crearCliente(clienteNuevo);
        var transaccion = TransactionAspectSupport.currentTransactionStatus();
        Object punto = transaccion.createSavepoint();
        try {
            int servicio = crearServicio(clienteCreado, datos);
            transaccion.releaseSavepoint(punto);
            return new ResultadoRegistro(clienteCreado, servicio, null);
        } catch (ResponseStatusException error) {
            transaccion.rollbackToSavepoint(punto);
            transaccion.releaseSavepoint(punto);
            return new ResultadoRegistro(clienteCreado, null, error.getReason());
        } catch (DataIntegrityViolationException error) {
            transaccion.rollbackToSavepoint(punto);
            transaccion.releaseSavepoint(punto);
            return new ResultadoRegistro(clienteCreado, null, "Revisa los datos del servicio e inténtalo de nuevo.");
        }
    }

    // Guarda al cliente y avisa si su correo ya está registrado.
    private int crearCliente(ClienteNuevo datos) {
        String nombre = textoCliente(datos.nombre(), "el nombre", 30, true);
        String apellidos = textoCliente(datos.apellidos(), "los apellidos", 40, true);
        String telefono = textoCliente(datos.telefono(), "el teléfono", 15, false);
        String correo = textoCliente(datos.correo(), "el correo", 60, false);
        if (correo != null && !correo.matches("[^\\s@]+@[^\\s@]+")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ingresa un correo válido.");
        }

        var ids = jdbcTemplate.queryForList("""
                INSERT INTO lavanderia.cliente (nombre, apellidos, telefono, correo)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (correo) DO NOTHING
                RETURNING id_cliente
                """, Integer.class, nombre, apellidos, telefono, correo);
        if (ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese correo ya está registrado. Selecciona al cliente existente.");
        }
        return ids.getFirst();
    }

    // Revisa que los datos del cliente tengan el tamaño permitido.
    private String textoCliente(String valor, String campo, int maximo, boolean obligatorio) {
        String texto = valor == null ? "" : valor.strip();
        if (obligatorio && texto.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ingresa " + campo + " del cliente.");
        }
        if (texto.codePointCount(0, texto.length()) > maximo) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Revisa " + campo + " del cliente.");
        }
        return texto.isEmpty() ? null : texto;
    }

    // Elige cómo registrar el servicio según su tipo.
    private int crearServicio(Integer cliente, DatosServicio datos) {
        return datos.autoservicio()
                ? crearAutoservicio(cliente, datos.empleado(), datos.maquina(), datos.metodo(), datos.observaciones())
                : crearEncargo(cliente, datos.empleado(), datos.producto(), datos.cantidad(), datos.observaciones());
    }

    public record ClienteNuevo(String nombre, String apellidos, String telefono, String correo) {}

    public record DatosServicio(boolean autoservicio, int empleado, Integer maquina, Integer producto,
                                BigDecimal cantidad, String metodo, String observaciones) {}

    public record ResultadoRegistro(Integer cliente, Integer servicio, String error) {}

    // Registra y cobra el autoservicio al momento, y deja la máquina en uso.
    private int crearAutoservicio(Integer cliente, Integer empleado, Integer maquina, String metodo, String observaciones) {
        validarMetodoPago(metodo);
        if (maquina == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona una máquina disponible.");
        }
        Map<String, Object> equipo = buscarFila("""
                SELECT m.tarifa_ciclo, m.estado_operativo,
                       EXISTS (SELECT 1 FROM lavanderia.servicio_maquina sm
                               WHERE sm.id_maquina = m.id_maquina AND sm.fin IS NULL) AS ciclo_abierto
                FROM lavanderia.maquina m WHERE m.id_maquina = ? FOR UPDATE
                """, maquina, "No se encontró la máquina.");
        if (!"Disponible".equals(equipo.get("estado_operativo")) || Boolean.TRUE.equals(equipo.get("ciclo_abierto"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Esa máquina ya no está disponible.");
        }
        BigDecimal importe = (BigDecimal) equipo.get("tarifa_ciclo");
        validarImporte(importe);

        int id = insertarServicio("Autoservicio", "En proceso", cliente, empleado, observaciones);
        jdbcTemplate.update("""
                INSERT INTO lavanderia.servicio_maquina (id_servicio, id_maquina, inicio, tarifa_aplicada)
                VALUES (?, ?, CURRENT_TIMESTAMP, ?)
                """, id, maquina, importe);
        registrarPagoDeAutoservicio(id, cliente, metodo, importe);
        jdbcTemplate.update("UPDATE lavanderia.maquina SET estado_operativo = 'En uso' WHERE id_maquina = ?", maquina);
        return id;
    }

    // Registra el encargo con el producto y la cantidad, y deja el cobro para después.
    private int crearEncargo(Integer cliente, Integer empleado, Integer producto, BigDecimal cantidad, String observaciones) {
        if (producto == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un producto.");
        }
        if (cantidad == null || cantidad.signum() <= 0 || cantidad.stripTrailingZeros().scale() > 2
                || cantidad.compareTo(CANTIDAD_MAXIMA) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ingresa una cantidad positiva con hasta dos decimales.");
        }
        Map<String, Object> articulo = buscarFila("""
                SELECT precio_base FROM lavanderia.producto WHERE id_producto = ?
                """, producto, "No se encontró el producto.");
        BigDecimal precio = (BigDecimal) articulo.get("precio_base");
        validarImporte(cantidad.multiply(precio).setScale(2, RoundingMode.HALF_UP));

        int id = insertarServicio("Por encargo", "Pendiente", cliente, empleado, observaciones);
        jdbcTemplate.update("""
                INSERT INTO lavanderia.servicio_producto (id_servicio, id_producto, cantidad, precio_aplicado)
                VALUES (?, ?, ?, ?)
                """, id, producto, cantidad, precio);
        return id;
    }

    // Guarda los datos básicos del servicio y devuelve su folio.
    private int insertarServicio(String tipo, String estado, Integer cliente, Integer empleado, String observaciones) {
        if (cliente == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un cliente.");
        }
        String nota = observaciones == null ? null : observaciones.strip();
        if (nota != null && nota.length() > 250) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Las observaciones admiten hasta 250 caracteres.");
        }
        return jdbcTemplate.queryForObject("""
                INSERT INTO lavanderia.servicio (tipo, estado, id_cliente, id_empleado, observaciones)
                VALUES (?, ?, ?, ?, NULLIF(?, ''))
                RETURNING id_servicio
                """, Integer.class, tipo, estado, cliente, empleado, nota);
    }

    // Busca un registro por su clave y avisa si no existe.
    Map<String, Object> buscarFila(String sql, int id, String mensaje) {
        List<Map<String, Object>> filas = jdbcTemplate.queryForList(sql, id);
        if (filas.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, mensaje);
        }
        return filas.getFirst();
    }

    // Comprueba que el importe sea positivo y esté dentro del límite permitido.
    private void validarImporte(BigDecimal importe) {
        if (importe.signum() <= 0 || importe.compareTo(MONTO_MAXIMO) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El importe del servicio debe ser positivo y válido.");
        }
    }
    private RuntimeException traducirErrorDeOperacion(DataAccessException error) {
        if (error.getMostSpecificCause() instanceof SQLException sql && "P0001".equals(sql.getSQLState())) {
            String mensaje = sql.getMessage().lines().findFirst().orElse("No se pudo completar la operación.");
            return new ResponseStatusException(HttpStatus.CONFLICT, mensaje.replaceFirst("^ERROR:\\s*", ""), error);
        }
        return error;
    }

}
