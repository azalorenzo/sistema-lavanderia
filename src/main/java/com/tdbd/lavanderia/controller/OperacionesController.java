package com.tdbd.lavanderia.controller;

import com.tdbd.lavanderia.service.AutenticacionService.Cuenta;
import com.tdbd.lavanderia.service.OperacionesService;
import com.tdbd.lavanderia.service.lavanderiaService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Controller
class OperacionesController {
    private static final List<String> ESTADOS = List.of("Pendiente", "En proceso", "Listo", "Entregado", "Cancelado");
    static final Formato FORMATO = new Formato();
    private final OperacionesService service;
    private final lavanderiaService consultas;

    // Deja listas las herramientas que usan las pantallas.
    OperacionesController(OperacionesService service, lavanderiaService consultas) {
        this.service = service;
        this.consultas = consultas;
    }

    // Permite que las pantallas muestren los folios, las fechas y los importes con el mismo formato.
    @ModelAttribute("formato")
    Formato formato() {
        return FORMATO;
    }

    // Comparte con las pantallas los datos de la persona que inició sesión.
    @ModelAttribute("cuenta")
    Cuenta cuenta(@AuthenticationPrincipal Cuenta cuenta) {
        return cuenta;
    }

    // Muestra el resumen del día y los últimos ocho servicios.
    @GetMapping({"/", "/resumen"})
    String resumen(Model model) {
        model.addAllAttributes(consultas.obtenerResumenJornada());
        model.addAttribute("servicios", service.obtenerServicios().stream().limit(8).toList());
        return "resumen";
    }

    // Muestra los servicios y permite buscarlos por folio, cliente o estado.
    @GetMapping("/servicios")
    String servicios(@RequestParam(defaultValue = "") String query,
                     @RequestParam(defaultValue = "") String estado, Model model) {
        String buscar = normalizar(query);
        List<Map<String, Object>> filas = new ArrayList<>();
        for (Map<String, Object> servicio : service.obtenerServicios()) {
            if (!estado.isBlank() && !estado.equals(servicio.get("estado"))) {
                continue;
            }
            String folio = FORMATO.servicio((Number) servicio.get("id_servicio"));
            String texto = normalizar(folio + " " + servicio.get("cliente"));
            if (texto.contains(buscar)) {
                filas.add(servicio);
            }
        }
        model.addAttribute("servicios", filas);
        model.addAttribute("estados", ESTADOS);
        model.addAttribute("query", query);
        model.addAttribute("estado", estado);
        return "servicios";
    }

    // Muestra el detalle del servicio y los botones que se pueden usar.
    @GetMapping("/servicios/{id}")
    String detalle(@PathVariable int id, Model model) {
        var fila = consultas.obtenerDetalleConSaldo(id);
        boolean esAutoservicio = "Autoservicio".equals(fila.get("tipo"));
        String estado = (String) fila.get("estado");
        String accion = switch (estado) {
            case "Pendiente" -> "Iniciar servicio";
            case "En proceso" -> esAutoservicio ? "Finalizar ciclo" : "Marcar como listo";
            case "Listo" -> "Marcar como entregado";
            default -> null;
        };
        boolean pagado = Boolean.TRUE.equals(fila.get("pagado"));
        boolean vaAEntregar = "Listo".equals(estado) || (esAutoservicio && "En proceso".equals(estado));
        boolean faltaPagoParaEntregar = vaAEntregar && !pagado;

        model.addAttribute("servicio", fila);
        model.addAttribute("partidas", service.obtenerDetalleServicio(id, esAutoservicio));
        model.addAttribute("autoservicio", esAutoservicio);
        model.addAttribute("accion", faltaPagoParaEntregar ? null : accion);
        model.addAttribute("faltaPagoParaEntregar", faltaPagoParaEntregar);
        model.addAttribute("puedeCobrar", !esAutoservicio && ((BigDecimal) fila.get("saldo")).signum() > 0);
        model.addAttribute("eliminable", service.puedeEliminarServicio(fila, pagado));
        model.addAttribute("metodos", lavanderiaService.METODOS_PAGO);
        return "servicio-detalle";
    }

    // Intenta avanzar el servicio al siguiente estado y muestra el resultado.
    @PostMapping("/servicios/{id}/estado")
    String avanzar(@PathVariable int id, @RequestParam String estado, RedirectAttributes flash) {
        try {
            service.avanzarServicio(id, estado);
            flash.addFlashAttribute("mensaje", "Estado actualizado.");
        } catch (ResponseStatusException error) {
            if (error.getStatusCode() == HttpStatus.NOT_FOUND) {
                throw error;
            }
            flash.addFlashAttribute("error", error.getReason());
        } catch (DataIntegrityViolationException error) {
            flash.addFlashAttribute("error", "No se pudo actualizar el estado. Revisa el servicio antes de volver a intentarlo.");
        }
        return "redirect:/servicios/" + id;
    }

    // Registra el pago de un encargo y muestra el folio del cobro.
    @PostMapping("/servicios/{id}/pago")
    String cobrar(@PathVariable int id, @RequestParam String metodo, RedirectAttributes flash) {
        try {
            int pago = consultas.registrarPagoEncargo(id, metodo);
            flash.addFlashAttribute("mensaje", "Pago " + FORMATO.pago(pago) + " registrado.");
        } catch (ResponseStatusException error) {
            if (error.getStatusCode() == HttpStatus.NOT_FOUND) {
                throw error;
            }
            flash.addFlashAttribute("error", error.getReason());
        } catch (DataIntegrityViolationException error) {
            flash.addFlashAttribute("error", "No se pudo registrar el pago. Revisa el servicio antes de volver a cobrar.");
        }
        return "redirect:/servicios/" + id;
    }

    // Intenta eliminar el servicio y avisa si se pudo.
    @PostMapping("/api/servicios/{id}/eliminar")
    String eliminarServicio(@PathVariable int id, RedirectAttributes flash) {
        try {
            service.eliminarServicio(id);
            flash.addFlashAttribute("mensaje", "Servicio eliminado.");
            return "redirect:/servicios";
        } catch (ResponseStatusException error) {
            flash.addFlashAttribute("error", error.getReason());
            if (error.getStatusCode() == HttpStatus.NOT_FOUND) {
                return "redirect:/servicios";
            }
        } catch (DataIntegrityViolationException error) {
            flash.addFlashAttribute("error", "No se pudo eliminar el servicio porque tiene registros asociados.");
        }
        return "redirect:/servicios/" + id;
    }

    // Muestra los cobros de hoy o los servicios que siguen sin pagar.
    @GetMapping("/pagos")
    String pagos(@RequestParam(defaultValue = "") String vista, Model model) {
        boolean pendientes = "sin-pago".equals(vista);
        model.addAttribute("pendientes", pendientes);
        model.addAttribute("filas", pendientes ? service.obtenerServiciosSinPago() : service.obtenerPagosDeHoy());
        return "pagos";
    }

    // Muestra los clientes y permite ver solo los que usaron ambos tipos de servicio.
    @GetMapping("/clientes")
    String clientes(@RequestParam(defaultValue = "") String filtro, Model model) {
        boolean ambos = "ambos".equals(filtro);
        model.addAttribute("ambos", ambos);
        model.addAttribute("clientes", service.obtenerClientesConTelefono(ambos));
        return "clientes";
    }

    // Muestra al personal y sus cuentas.
    @GetMapping("/empleados")
    String empleados(Model model) {
        model.addAttribute("empleados", service.obtenerEmpleados());
        return "empleados";
    }

    // Muestra las máquinas de la lavandería.
    @GetMapping("/maquinas")
    String maquinas(Model model) {
        model.addAttribute("maquinas", service.obtenerMaquinas());
        return "maquinas";
    }

    // Quita acentos y pasa el texto a minúsculas para facilitar la búsqueda.
    private String normalizar(String texto) {
        String textoDescompuesto = Normalizer.normalize(texto, Normalizer.Form.NFD);
        String sinAcentos = textoDescompuesto.replaceAll("\\p{M}", "");
        String recortado = sinAcentos.strip();
        return recortado.toLowerCase(Locale.ROOT);
    }

    public static final class Formato {
        private static final Locale MEXICO = Locale.forLanguageTag("es-MX");
        private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");
        private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZONA);
        private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm").withZone(ZONA);

        // Muestra el folio del servicio como S-001.
        public String servicio(Number id) {
            return String.format(Locale.ROOT, "S-%03d", id.intValue());
        }

        // Muestra el folio del pago como P-001.
        public String pago(Number id) {
            return String.format(Locale.ROOT, "P-%03d", id.intValue());
        }

        // Muestra el importe en pesos mexicanos.
        public String dinero(Number monto) {
            return NumberFormat.getCurrencyInstance(MEXICO).format(monto);
        }

        // Muestra la fecha y la hora, o un guion si falta la fecha.
        public String fecha(Date fecha) {
            return fecha == null ? "—" : FECHA.format(fecha.toInstant());
        }

        // Muestra solo la hora.
        public String hora(Date fecha) {
            return HORA.format(fecha.toInstant());
        }
    }
}
