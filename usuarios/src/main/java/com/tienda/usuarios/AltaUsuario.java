package com.tienda.usuarios;

import java.util.ArrayList;
import java.util.List;

/** Cuerpo de usuarios/alta_usuario. La foto va en Base64 y es opcional. */
public record AltaUsuario(
        String email,
        String password,
        String nombre,
        String apellidoPaterno,
        String apellidoMaterno,
        String fechaNacimiento,
        Long telefono,
        String genero,
        String foto) {

    /** Valida los campos obligatorios y devuelve 400 con la lista de los que faltan. */
    public void valida() {
        List<String> faltantes = new ArrayList<>();
        if (vacio(email)) faltantes.add("email");
        if (vacio(password)) faltantes.add("password");
        if (vacio(nombre)) faltantes.add("nombre");
        if (vacio(apellidoPaterno)) faltantes.add("apellido_paterno");
        if (vacio(fechaNacimiento)) faltantes.add("fecha_nacimiento");
        if (!faltantes.isEmpty()) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: " + String.join(", ", faltantes));
        }
        if (genero != null && genero.length() != 1) {
            throw ApiException.solicitudInvalida("genero debe ser un solo caracter");
        }
    }

    private static boolean vacio(String s) {
        return s == null || s.isBlank();
    }
}
