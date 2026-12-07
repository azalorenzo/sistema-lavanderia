package com.tdbd.lavanderia.controller;

import com.tdbd.lavanderia.service.AutenticacionService.Cuenta;
import com.tdbd.lavanderia.service.OperacionesService;
import com.tdbd.lavanderia.service.lavanderiaService;
import com.tdbd.lavanderia.service.lavanderiaService.ClienteNuevo;
import com.tdbd.lavanderia.service.lavanderiaService.DatosServicio;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.view.RedirectView;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Controller
public class lavanderiaController {

    private final lavanderiaService service;
    private final OperacionesService operaciones;

    public lavanderiaController(lavanderiaService service, OperacionesService operaciones) {
        this.service = service;
        this.operaciones = operaciones;
    }

    @GetMapping("/api/productos")
    public ResponseEntity<List<Map<String, Object>>> listarProductos(){
        List<Map<String, Object>> productos = service.obtenerProductos();
        return ResponseEntity.ok(productos);
    }

    @GetMapping("/api/servicios")
    @ResponseBody
    public List<Map<String, Object>> listarServicios() {
        return service.obtenerServicios();
    }

    @GetMapping("/api/servicios/listos-pagados")
    @ResponseBody
    public List<Map<String, Object>> listarEncargosListosPagados() {
        return service.obtenerEncargosListosPagados();
    }

    // Rúbrica 4.2. Muestra en Servicios los encargos que están listos y pagados.
    @GetMapping("/servicios/listos-pagados")
    String encargosListosPagados(@AuthenticationPrincipal Cuenta cuenta, Model model) {
        model.addAttribute("cuenta", cuenta);
        model.addAttribute("formato", OperacionesController.FORMATO);
        model.addAttribute("listosPagados", true);
        model.addAttribute("servicios", service.obtenerEncargosListosPagados());
        return "servicios";
    }

    @GetMapping("/api/clientes")
    @ResponseBody
    public List<Map<String, Object>> listarClientes() {
        return service.obtenerClientes();
    }

    @GetMapping({"/api/clientes/ambos-tipos", "/api/reportes/clientes-ambos-tipos"})
    @ResponseBody
    public List<Map<String, Object>> listarClientesConAmbosTipos() {
        return service.obtenerClientesConAmbosTipos();
    }

    @GetMapping("/api/pagos")
    @ResponseBody
    public List<Map<String, Object>> listarPagosDeHoy() {
        return service.obtenerPagosDeHoy();
    }

    @GetMapping({"/api/pagos/servicios-sin-pago", "/api/reportes/servicios-sin-pago"})
    @ResponseBody
    public List<Map<String, Object>> listarServiciosSinPago() {
        return service.obtenerServiciosSinPago();
    }

    // Rúbrica 6.2. Corregir el método genera una entrada en la bitácora de pagos.
    @PostMapping("/api/servicios/{id}/pago/metodo")
    public RedirectView corregirMetodoPago(@PathVariable int id, @RequestParam String metodo, RedirectAttributes flash) {
        try {
            if (service.corregirMetodoPago(id, metodo)) {
                flash.addFlashAttribute("mensaje", "Método de pago actualizado.");
            } else {
                flash.addFlashAttribute("error", "No hay un pago con un método distinto para corregir.");
            }
        } catch (ResponseStatusException error) {
            flash.addFlashAttribute("error", error.getReason());
        } catch (DataIntegrityViolationException error) {
            flash.addFlashAttribute("error", "No se pudo cambiar el método de pago. Revisa el cobro registrado.");
        }
        return new RedirectView("/servicios/" + id, true);
    }
    // Abre el formulario para registrar un servicio nuevo.
    @GetMapping("/servicios/nuevo")
    String nuevoServicio(@RequestParam(defaultValue = "encargo") String tipo,
                         @RequestParam(defaultValue = "false") boolean clienteNuevo,
                         @AuthenticationPrincipal Cuenta cuenta, Model model) {
        if (!model.containsAttribute("formulario")) {
            model.addAttribute("formulario", new NuevoServicio(tipo, null, null, null, null, null, null,
                    clienteNuevo, null, null, null, null));
        }
        return formulario(tipo, cuenta, model);
    }

    // Rúbrica 7.2. Si solo se guardó el cliente, lo deja seleccionado para reintentar.
    @PostMapping("/servicios")
    String registrarServicio(@ModelAttribute("formulario") NuevoServicio datos, BindingResult binding,
                            @AuthenticationPrincipal Cuenta cuenta, Model model,
                            RedirectAttributes flash, HttpServletResponse response) {
        boolean esAutoservicio = autoservicio(datos.tipo());
        if (binding.hasErrors()) {
            model.addAttribute("error", "Revisa los valores del formulario.");
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return formulario(datos.tipo(), cuenta, model);
        }
        try {
            ClienteNuevo clienteNuevo = Boolean.TRUE.equals(datos.clienteNuevo())
                    ? new ClienteNuevo(datos.nombreCliente(), datos.apellidosCliente(), datos.telefonoCliente(), datos.correoCliente())
                    : null;
            var resultado = service.registrarServicio(datos.cliente(), clienteNuevo,
                    new DatosServicio(esAutoservicio, cuenta.getIdEmpleado(), datos.maquina(), datos.producto(),
                            datos.cantidad(), datos.metodo(), datos.observaciones()));
            if (resultado.servicio() == null) {
                flash.addFlashAttribute("mensaje", "El cliente quedó registrado.");
                flash.addFlashAttribute("error", "El servicio no se registró. " + resultado.error());
                flash.addFlashAttribute("formulario", new NuevoServicio(datos.tipo(), resultado.cliente(), datos.maquina(),
                        datos.producto(), datos.cantidad(), datos.metodo(), datos.observaciones(),
                        false, null, null, null, null));
                flash.addAttribute("tipo", datos.tipo());
                return "redirect:/servicios/nuevo";
            }
            flash.addFlashAttribute("mensaje", esAutoservicio ? "Autoservicio registrado y pagado." : "Encargo registrado.");
            return "redirect:/servicios/" + resultado.servicio();
        } catch (ResponseStatusException error) {
            model.addAttribute("error", error.getReason());
            response.setStatus(error.getStatusCode().value());
        } catch (DataIntegrityViolationException error) {
            model.addAttribute("error", "No se pudo registrar el servicio. Revisa el cliente y el servicio elegidos.");
            response.setStatus(HttpStatus.CONFLICT.value());
        }
        return formulario(datos.tipo(), cuenta, model);
    }

    // Prepara las opciones del formulario según el tipo de servicio.
    private String formulario(String tipo, Cuenta cuenta, Model model) {
        boolean esAutoservicio = autoservicio(tipo);
        model.addAttribute("cuenta", cuenta);
        model.addAttribute("formato", OperacionesController.FORMATO);
        model.addAttribute("autoservicio", esAutoservicio);
        model.addAttribute("clientes", service.obtenerClientes());
        if (esAutoservicio) {
            model.addAttribute("maquinas", operaciones.obtenerMaquinas().stream()
                    .filter(m -> "Disponible".equals(m.get("estado_operativo"))).toList());
            model.addAttribute("metodos", lavanderiaService.METODOS_PAGO);
        } else {
            model.addAttribute("productos", operaciones.obtenerProductos());
        }
        return "servicio-formulario";
    }

    // Distingue entre autoservicio y encargo y avisa si el tipo es inválido.
    private boolean autoservicio(String tipo) {
        if ("autoservicio".equals(tipo)) {
            return true;
        }
        if ("encargo".equals(tipo)) {
            return false;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un tipo de servicio.");
    }

    public record NuevoServicio(String tipo, Integer cliente, Integer maquina,
                                Integer producto, BigDecimal cantidad, String metodo, String observaciones,
                                Boolean clienteNuevo, String nombreCliente, String apellidosCliente,
                                String telefonoCliente, String correoCliente) {}


}

