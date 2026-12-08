package com.tienda.articulos;

import java.math.BigDecimal;
import java.util.List;

/** Cuerpo de articulos/alta_articulo; las fotos van en Base64. Los campos son objetos para distinguir "falta" de 0. */
public record AltaArticulo(String nombre, String descripcion, BigDecimal precio, Integer cantidad,
                           List<String> fotos) {}
