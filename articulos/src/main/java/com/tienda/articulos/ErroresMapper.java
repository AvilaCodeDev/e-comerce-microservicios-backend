package com.tienda.articulos;

import com.fasterxml.jackson.core.JsonProcessingException;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Convención de errores: 4xx con mensaje claro; cualquier otro fallo es 500 sin detalles internos. */
@Provider
public class ErroresMapper implements ExceptionMapper<Throwable> {

    private static final Logger LOG = Logger.getLogger(ErroresMapper.class.getName());

    @Override
    public Response toResponse(Throwable e) {
        if (e instanceof ApiException api) {
            return respuesta(api.status(), api.getMessage());
        }
        if (e instanceof JsonProcessingException || e instanceof ProcessingException) {
            return respuesta(400, "El cuerpo de la solicitud no es un JSON válido");
        }
        if (e instanceof WebApplicationException web && web.getResponse().getStatus() < 500) {
            int status = web.getResponse().getStatus();
            return respuesta(status, mensajeHttp(status));
        }
        LOG.log(Level.SEVERE, "Error inesperado", e);
        return respuesta(500, "Error interno del servidor");
    }

    private static String mensajeHttp(int status) {
        return switch (status) {
            case 404 -> "Operación no encontrada";
            case 405 -> "Método no permitido: usa POST";
            case 415 -> "El Content-Type debe ser application/json";
            default -> "Solicitud inválida";
        };
    }

    private static Response respuesta(int status, String mensaje) {
        return Response.status(status).type(MediaType.APPLICATION_JSON).entity(new Mensaje(mensaje)).build();
    }
}
