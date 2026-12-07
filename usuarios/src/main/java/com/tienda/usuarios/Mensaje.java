package com.tienda.usuarios;

/** Cuerpo JSON estándar: {"mensaje": "..."}. */
public record Mensaje(String mensaje) {
    public static final Mensaje OK = new Mensaje("OK");
}
