package com.tienda.articulos;

/** Error con código HTTP y mensaje para el cliente (400 negocio/validación, 401 sin sesión). */
public class ApiException extends RuntimeException {

    private final int status;

    public ApiException(int status, String mensaje) {
        super(mensaje);
        this.status = status;
    }

    public int status() {
        return status;
    }

    public static ApiException solicitudInvalida(String mensaje) {
        return new ApiException(400, mensaje);
    }

    public static ApiException noAutorizado(String mensaje) {
        return new ApiException(401, mensaje);
    }
}
