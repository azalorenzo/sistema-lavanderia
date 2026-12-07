package com.tdbd.lavanderia.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
public class AutenticacionService implements UserDetailsService {
    private final JdbcTemplate jdbcTemplate;

    public AutenticacionService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Cuenta loadUserByUsername(String usuario) {
        var cuentas = jdbcTemplate.query("""
                SELECT u.nombre_usuario, u.contrasena_hash, u.id_empleado,
                       CONCAT_WS(' ', e.nombre, e.apellidos) AS nombre,
                       r.nombre AS rol
                FROM lavanderia.usuario u
                JOIN lavanderia.empleado e ON e.id_empleado = u.id_empleado
                JOIN lavanderia.rol r ON r.id_rol = u.id_rol
                WHERE u.nombre_usuario = ?
                """, (fila, numero) -> new Cuenta(fila.getString("nombre_usuario"),
                fila.getString("contrasena_hash"), fila.getInt("id_empleado"),
                fila.getString("nombre"), fila.getString("rol")), usuario);

        if (cuentas.isEmpty()) {
            throw new UsernameNotFoundException("Usuario no encontrado.");
        }
        return cuentas.getFirst();
    }

    public static final class Cuenta extends User {
        private final int idEmpleado;
        private final String nombre;
        private final String rol;

        private Cuenta(String usuario, String hash, int idEmpleado, String nombre, String rol) {
            super(usuario, hash, List.of(new SimpleGrantedAuthority("ROLE_" + rol.toUpperCase(Locale.ROOT))));
            this.idEmpleado = idEmpleado;
            this.nombre = nombre;
            this.rol = rol;
        }

        public int getIdEmpleado() {
            return idEmpleado;
        }

        public String getNombre() {
            return nombre;
        }

        public String getRol() {
            return rol;
        }
    }
}
