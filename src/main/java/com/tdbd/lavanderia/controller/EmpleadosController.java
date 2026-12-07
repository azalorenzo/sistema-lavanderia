package com.tdbd.lavanderia.controller;

import com.tdbd.lavanderia.service.AutenticacionService.Cuenta;
import com.tdbd.lavanderia.service.EmpleadosService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/empleados")
class EmpleadosController {
    private final EmpleadosService service;

    EmpleadosController(EmpleadosService service) {
        this.service = service;
    }

    @GetMapping("/nuevo")
    String nuevo(@AuthenticationPrincipal Cuenta cuenta, Model model) {
        model.addAttribute("formulario", new AltaEmpleado(null, null, null, null, null));
        return formulario(cuenta, model);
    }

    @PostMapping
    String registrar(@ModelAttribute("formulario") AltaEmpleado datos, BindingResult binding,
                     @RequestParam(required = false) String contrasena,
                     @AuthenticationPrincipal Cuenta cuenta, Model model,
                     RedirectAttributes flash, HttpServletResponse response) {
        if (binding.hasErrors()) {
            model.addAttribute("error", "Revisa los datos del formulario.");
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return formulario(cuenta, model);
        }
        try {
            service.registrar(datos.nombre(), datos.apellidos(), datos.telefono(),
                    datos.usuario(), contrasena, datos.rol());
            flash.addFlashAttribute("mensaje", "Empleado y cuenta creados.");
            return "redirect:/empleados";
        } catch (ResponseStatusException error) {
            model.addAttribute("error", error.getReason());
            response.setStatus(error.getStatusCode().value());
        } catch (DataIntegrityViolationException error) {
            model.addAttribute("error", "No se pudo crear la cuenta. Revisa el rol e inténtalo de nuevo.");
            response.setStatus(HttpStatus.CONFLICT.value());
        }
        return formulario(cuenta, model);
    }

    private String formulario(Cuenta cuenta, Model model) {
        model.addAttribute("cuenta", cuenta);
        model.addAttribute("roles", service.obtenerRoles());
        return "empleado-formulario";
    }

    public record AltaEmpleado(String nombre, String apellidos, String telefono,
                                String usuario, Integer rol) {}
}
