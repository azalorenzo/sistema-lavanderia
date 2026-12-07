package com.tdbd.lavanderia.service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Service
public class EmpleadosService {
    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;

    public EmpleadosService(JdbcTemplate jdbcTemplate, PasswordEncoder passwordEncoder) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
    }

    public List<Map<String, Object>> obtenerRoles() {
        return jdbcTemplate.queryForList("SELECT id_rol, nombre FROM lavanderia.rol ORDER BY nombre");
    }

    @Transactional
    public void registrar(String nombre, String apellidos, String telefono,
                          String usuario, String contrasena, Integer rol) {
        nombre = texto(nombre, "el nombre", 30, true);
        apellidos = texto(apellidos, "los apellidos", 40, true);
        telefono = texto(telefono, "el teléfono", 15, false);
        usuario = texto(usuario, "el usuario", 25, true);
        if (!usuario.matches("[A-Za-z0-9._-]+")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El usuario admite letras sin acentos, números, puntos, guiones y guiones bajos.");
        }
        if (contrasena == null || contrasena.isBlank() || contrasena.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Escribe una contraseña válida de hasta 72 bytes.");
        }
        if (rol == null || !Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM lavanderia.rol WHERE id_rol = ?)", Boolean.class, rol))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un rol válido.");
        }

        String hash = passwordEncoder.encode(contrasena);
        Integer empleado = jdbcTemplate.queryForObject("""
                INSERT INTO lavanderia.empleado (nombre, apellidos, telefono)
                VALUES (?, ?, ?)
                RETURNING id_empleado
                """, Integer.class, nombre, apellidos, telefono);

        int insertados = jdbcTemplate.update("""
                INSERT INTO lavanderia.usuario (nombre_usuario, contrasena_hash, id_empleado, id_rol)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (nombre_usuario) DO NOTHING
                """, usuario, hash, empleado, rol);
        if (insertados == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese nombre de usuario ya existe.");
        }
    }

    private String texto(String valor, String campo, int maximo, boolean obligatorio) {
        String texto = valor == null ? "" : valor.strip();
        if (obligatorio && texto.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ingresa " + campo + ".");
        }
        if (texto.codePointCount(0, texto.length()) > maximo) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Revisa " + campo + ". El máximo es de " + maximo + " caracteres.");
        }
        return texto.isEmpty() ? null : texto;
    }
}
