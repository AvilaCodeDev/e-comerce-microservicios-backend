package com.tienda.articulos;

/** Cuerpo JSON estándar: {"mensaje": "..."}. */
public record Mensaje(String mensaje) {
    public static final Mensaje OK = new Mensaje("OK");
}
