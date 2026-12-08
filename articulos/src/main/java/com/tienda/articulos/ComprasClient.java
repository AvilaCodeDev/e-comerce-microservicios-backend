package com.tienda.articulos;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Cliente HTTP del endpoint interno compras/alta_articulo (Existencias iniciales). */
public class ComprasClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final URI altaArticulo;

    public ComprasClient(String baseUrl) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.altaArticulo = URI.create(base + "/compras/alta_articulo");
    }

    /** Falla con 400 y el mensaje de compras si no registra las Existencias, para que el alta haga rollback. */
    public void altaArticulo(long idArticulo, int cantidad) {
        String cuerpo = "{\"id_articulo\":" + idArticulo + ",\"cantidad\":" + cantidad + "}";
        HttpRequest request = HttpRequest.newBuilder(altaArticulo)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo))
                .build();
        HttpResponse<String> respuesta;
        try {
            respuesta = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw ApiException.solicitudInvalida(
                    "No se pudo registrar las Existencias: servicio de compras no disponible");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiException.solicitudInvalida("No se pudo registrar las Existencias: solicitud interrumpida");
        }
        if (respuesta.statusCode() != 200) throw ApiException.solicitudInvalida(mensajeDe(respuesta));
    }

    private static String mensajeDe(HttpResponse<String> respuesta) {
        try {
            JsonNode mensaje = MAPPER.readTree(respuesta.body()).get("mensaje");
            if (mensaje != null && !mensaje.asText().isBlank()) return mensaje.asText();
        } catch (IOException | RuntimeException e) {
            // cuerpo que no es JSON: se usa el mensaje genérico
        }
        return "No se pudo registrar las Existencias (compras respondió " + respuesta.statusCode() + ")";
    }
}
