package com.tienda.compras;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Cliente HTTP de articulos/consulta_articulo, que pide el token del Usuario que hace la petición. */
public class ArticulosClient {

    /** Datos del Artículo que necesita el Carrito. */
    public record Articulo(String nombre, BigDecimal precio) {}

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final URI consultaArticulo;

    public ArticulosClient(String baseUrl) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.consultaArticulo = URI.create(base + "/articulos/consulta_articulo");
    }

    /** Cualquier respuesta distinta de 200 es un fallo inesperado (500): el Carrito solo guarda Artículos existentes. */
    public Articulo consulta(String token, long idArticulo) {
        HttpRequest request = HttpRequest.newBuilder(consultaArticulo)
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"id_articulo\":" + idArticulo + "}"))
                .build();
        HttpResponse<String> respuesta;
        try {
            respuesta = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo contactar al servicio de artículos", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al contactar al servicio de artículos", e);
        }
        if (respuesta.statusCode() != 200) {
            throw new IllegalStateException("consulta_articulo respondió " + respuesta.statusCode());
        }
        try {
            JsonNode json = MAPPER.readTree(respuesta.body());
            return new Articulo(json.get("nombre").asText(), json.get("precio").decimalValue());
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Respuesta inválida de consulta_articulo", e);
        }
    }
}
