package com.tienda.usuarios;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Validaciones de campos compartidas por las operaciones de usuarios (siempre 400 con mensaje claro). */
final class Campos {

    /** Recibe pares nombre, valor y falla indicando cuáles vienen vacíos. */
    static void exige(String... paresNombreValor) {
        List<String> faltantes = new ArrayList<>();
        for (int i = 0; i < paresNombreValor.length; i += 2) {
            String valor = paresNombreValor[i + 1];
            if (valor == null || valor.isBlank()) faltantes.add(paresNombreValor[i]);
        }
        if (!faltantes.isEmpty()) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: " + String.join(", ", faltantes));
        }
    }

    static void genero(String genero) {
        if (genero != null && genero.length() != 1) {
            throw ApiException.solicitudInvalida("genero debe ser un solo caracter");
        }
    }

    static LocalDate fecha(String fechaNacimiento) {
        try {
            return LocalDate.parse(fechaNacimiento);
        } catch (DateTimeParseException e) {
            throw ApiException.solicitudInvalida("fecha_nacimiento debe tener el formato AAAA-MM-DD");
        }
    }

    /** Decodifica una foto Base64; devuelve null si no se envió. */
    static byte[] foto(String base64) {
        if (base64 == null || base64.isBlank()) return null;
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw ApiException.solicitudInvalida("foto debe estar en Base64 válido");
        }
    }

    private Campos() {}
}
