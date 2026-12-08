package com.tienda.articulos;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Cliente HTTP del endpoint interno usuarios/valida_token. */
public class UsuariosClient {

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final URI validaToken;

    public UsuariosClient(String baseUrl) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.validaToken = URI.create(base + "/usuarios/valida_token");
    }

    /** Falla con 401 si el servicio de usuarios rechaza el token; cualquier otro fallo es 500. */
    public void valida(String token) {
        HttpRequest request = HttpRequest.newBuilder(validaToken)
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<Void> respuesta;
        try {
            respuesta = http.send(request, HttpResponse.BodyHandlers.discarding());
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo contactar al servicio de usuarios", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al contactar al servicio de usuarios", e);
        }
        int status = respuesta.statusCode();
        if (status == 401) throw ApiException.noAutorizado("Token ausente o inválido");
        if (status != 200) throw new IllegalStateException("valida_token respondió " + status);
    }
}
