package com.tdbd.lavanderia.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.security.Principal;

@Controller
class AutenticacionController {
    @GetMapping("/login")
    String login(Principal cuenta) {
        return cuenta == null ? "login" : "redirect:/resumen";
    }
}
