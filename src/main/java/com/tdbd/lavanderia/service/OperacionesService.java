package com.tdbd.lavanderia.service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class OperacionesService {
    private final JdbcTemplate jdbcTemplate;
    private final lavanderiaService consultas;

    // Deja listo el acceso a los datos de la lavandería.
    public OperacionesService(JdbcTemplate jdbcTemplate, lavanderiaService consultas) {
        this.jdbcTemplate = jdbcTemplate;
        this.consultas = consultas;
    }

    // Busca los productos y sus precios.
    public List<Map<String, Object>> obtenerProductos() {
        return jdbcTemplate.queryForList("""
                SELECT id_producto, tipo_producto, unidad_cobro, precio_base
                FROM lavanderia.producto ORDER BY tipo_producto, id_producto
                """);
    }

    // Busca las máquinas con su estado, tarifa y programas.
    public List<Map<String, Object>> obtenerMaquinas() {
        return jdbcTemplate.queryForList("""
                SELECT m.id_maquina, m.capacidad_kg, m.tarifa_ciclo, m.estado_operativo,
                       STRING_AGG(mp.programa, ', ' ORDER BY mp.programa) AS programas
                FROM lavanderia.maquina m
                LEFT JOIN lavanderia.maquina_programa mp ON mp.id_maquina = m.id_maquina
                GROUP BY m.id_maquina ORDER BY m.id_maquina
                """);
    }

    // Busca los datos del personal junto con su usuario y rol.
    public List<Map<String, Object>> obtenerEmpleados() {
        return jdbcTemplate.queryForList("""
                SELECT e.id_empleado, e.nombre, e.apellidos, e.telefono,
                       u.nombre_usuario, r.nombre AS rol
                FROM lavanderia.empleado e
                LEFT JOIN lavanderia.usuario u ON u.id_empleado = e.id_empleado
                LEFT JOIN lavanderia.rol r ON r.id_rol = u.id_rol
                ORDER BY e.apellidos, e.nombre, e.id_empleado
                """);
    }

    // Reúne los servicios con sus totales e indica cuáles están pagados.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Map<String, Object>> obtenerServicios() {
        var servicios = consultas.obtenerServicios();
        var pagados = new HashSet<>(jdbcTemplate.queryForList(
                "SELECT DISTINCT id_servicio FROM lavanderia.pago", Integer.class));
        for (Map<String, Object> fila : servicios) {
            redondearTotal(fila);
            fila.put("pagado", pagados.contains(fila.get("id_servicio")));
        }
        return servicios;
    }

    // Obtiene la lista de clientes.
    public List<Map<String, Object>> obtenerClientes() {
        return consultas.obtenerClientes();
    }

    // Agrega el teléfono de cada cliente y, si se pide, deja solo los que usaron ambos tipos de servicio.
    public List<Map<String, Object>> obtenerClientesConTelefono(boolean ambos) {
        var clientes = ambos ? consultas.obtenerClientesConAmbosTipos() : consultas.obtenerClientes();
        Map<Integer, String> telefonos = new HashMap<>();
        jdbcTemplate.query("SELECT id_cliente, telefono FROM lavanderia.cliente", fila -> {
            telefonos.put(fila.getInt("id_cliente"), fila.getString("telefono"));
        });
        for (Map<String, Object> cliente : clientes) {
            String telefono = telefonos.get(cliente.get("id_cliente"));
            cliente.put("telefono", telefono);
        }
        return clientes;
    }

    // Obtiene los cobros registrados hoy.
    public List<Map<String, Object>> obtenerPagosDeHoy() {
        return consultas.obtenerPagosDeHoy();
    }

    // Reúne los servicios sin pagar y muestra cuánto debe cada uno.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Map<String, Object>> obtenerServiciosSinPago() {
        Set<Object> pendientes = new HashSet<>();
        for (Map<String, Object> servicio : consultas.obtenerServiciosSinPago()) {
            pendientes.add(servicio.get("id_servicio"));
        }

        List<Map<String, Object>> filas = new ArrayList<>();
        for (Map<String, Object> servicio : consultas.obtenerServicios()) {
            if (pendientes.contains(servicio.get("id_servicio"))) {
                redondearTotal(servicio);
                filas.add(servicio);
            }
        }
        return List.copyOf(filas);
    }

    // Redondea el total a dos decimales.
    private void redondearTotal(Map<String, Object> fila) {
        fila.put("total", ((BigDecimal) fila.get("total")).setScale(2, RoundingMode.HALF_UP));
    }

    // Busca los datos del ciclo de lavado o los productos del encargo.
    public List<Map<String, Object>> obtenerDetalleServicio(int id, boolean autoservicio) {
        if (autoservicio) {
            return jdbcTemplate.queryForList("""
                    SELECT id_maquina, inicio, fin, tarifa_aplicada
                    FROM lavanderia.servicio_maquina WHERE id_servicio = ?
                    ORDER BY inicio, id_maquina
                    """, id);
        }
        return jdbcTemplate.queryForList("""
                SELECT p.tipo_producto, p.unidad_cobro, sp.cantidad, sp.precio_aplicado
                FROM lavanderia.servicio_producto sp
                JOIN lavanderia.producto p ON p.id_producto = sp.id_producto
                WHERE sp.id_servicio = ? ORDER BY p.tipo_producto
                """, id);
    }

    // Pasa el servicio al siguiente estado y cierra el ciclo si termina un autoservicio.
    @Transactional
    public void avanzarServicio(int id, String estadoActual) {
        Map<String, Object> servicio = bloquearServicio(id);
        String estado = (String) servicio.get("estado");
        if (!estado.equals(estadoActual)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El estado cambió. Revisa el servicio e inténtalo de nuevo.");
        }
        boolean autoservicio = "Autoservicio".equals(servicio.get("tipo"));
        String siguiente = switch (estado) {
            case "Pendiente" -> "En proceso";
            case "En proceso" -> autoservicio ? "Entregado" : "Listo";
            case "Listo" -> "Entregado";
            default -> throw new ResponseStatusException(HttpStatus.CONFLICT, "El servicio ya está cerrado.");
        };
        boolean pasaAEntregado = "Entregado".equals(siguiente);
        if (pasaAEntregado && !tienePago(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Registra el pago antes de entregar el servicio.");
        }
        if (autoservicio && pasaAEntregado) {
            consultas.finalizarAutoservicio(id);
            return;
        }
        jdbcTemplate.update("""
                UPDATE lavanderia.servicio
                SET estado = ?, fecha_entrega = CASE WHEN ? = 'Entregado' THEN CURRENT_TIMESTAMP ELSE fecha_entrega END
                WHERE id_servicio = ?
                """, siguiente, siguiente, id);
    }

    // Rúbrica E.2. Eliminar un encargo sin pago y conservar el historial de los demás servicios.
    @Transactional
    public void eliminarServicio(int id) {
        var servicio = bloquearServicio(id);
        if (!puedeEliminarServicio(servicio, tienePago(id))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Solo se pueden eliminar encargos pendientes o cancelados que no tengan pago.");
        }
        jdbcTemplate.update("DELETE FROM lavanderia.servicio WHERE id_servicio = ?", id);
    }

    // Comprueba si el servicio ya tiene un pago registrado.
    private boolean tienePago(int id) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM lavanderia.pago WHERE id_servicio = ?)", Boolean.class, id));
    }

    // Revisa si el encargo sigue pendiente o está cancelado y aún no tiene pago.
    public boolean puedeEliminarServicio(Map<String, Object> servicio, boolean pagado) {
        return !pagado && "Por encargo".equals(servicio.get("tipo"))
                && ("Pendiente".equals(servicio.get("estado")) || "Cancelado".equals(servicio.get("estado")));
    }

    // Aparta el servicio mientras se cambia para evitar que dos personas lo modifiquen a la vez.
    private Map<String, Object> bloquearServicio(int id) {
        return consultas.buscarFila("SELECT tipo, estado FROM lavanderia.servicio WHERE id_servicio = ? FOR UPDATE",
                id, "No se encontró el servicio.");
    }

}
