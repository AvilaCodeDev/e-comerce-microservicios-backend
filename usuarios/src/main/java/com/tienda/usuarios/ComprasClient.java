package com.tienda.usuarios;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Cliente HTTP del endpoint interno compras/vacia_carrito_usuario. */
public class ComprasClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final URI vaciaCarritoUsuario;

    public ComprasClient(String baseUrl) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.vaciaCarritoUsuario = URI.create(base + "/compras/vacia_carrito_usuario");
    }

    /** Falla con 400 y el mensaje de compras si no vacía el Carrito, para que la baja no borre nada. */
    public void vaciaCarrito(long idUsuario) {
        HttpRequest request = HttpRequest.newBuilder(vaciaCarritoUsuario)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"id_usuario\":" + idUsuario + "}"))
                .build();
        HttpResponse<String> respuesta;
        try {
            respuesta = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw ApiException.solicitudInvalida("No se pudo vaciar el Carrito: servicio de compras no disponible");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiException.solicitudInvalida("No se pudo vaciar el Carrito: solicitud interrumpida");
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
        return "No se pudo vaciar el Carrito (compras respondió " + respuesta.statusCode() + ")";
    }
}
