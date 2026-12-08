package com.tienda.compras;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import org.glassfish.grizzly.http.server.HttpServer;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;

/** Seam único: la API HTTP del servicio sobre MySQL real; el servicio de usuarios se simula con WireMock. */
class ComprasApiTest {

    static final String TOKEN = "tokenValido0123456789";

    static MySQLContainer<?> mysql;
    static WireMockServer usuarios;
    static HttpServer server;
    static String baseUrl;
    static final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @BeforeAll
    static void arranca() throws IOException {
        mysql = new MySQLContainer<>("mysql:8.0")
                .withUsername("root")
                .withInitScript("sql/compras.sql");
        mysql.start();
        usuarios = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        usuarios.start();
        Config config = new Config(mysql.getHost(), mysql.getMappedPort(3306),
                "t92016630426bdgc", "root", mysql.getPassword(), false, "http://localhost:" + usuarios.port());
        int puerto;
        try (ServerSocket socket = new ServerSocket(0)) {
            puerto = socket.getLocalPort();
        }
        baseUrl = "http://localhost:" + puerto;
        server = GrizzlyHttpServerFactory.createHttpServer(URI.create(baseUrl), new ComprasApplication(config));
    }

    @AfterAll
    static void detiene() {
        if (server != null) server.shutdownNow();
        if (usuarios != null) usuarios.stop();
        if (mysql != null) mysql.stop();
    }

    @BeforeEach
    void preparaEscenario() throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            s.execute("DELETE FROM carrito_compra");
            s.execute("DELETE FROM stock");
        }
        usuarios.resetAll();
        usuarios.stubFor(WireMock.post(urlEqualTo("/usuarios/valida_token"))
                .willReturn(aResponse().withStatus(401)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"mensaje\":\"Token ausente o inválido\"}")));
        usuarios.stubFor(WireMock.post(urlEqualTo("/usuarios/valida_token"))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id_usuario\":7,\"email\":\"ana@correo.com\"}")));
    }

    static Connection conexion() throws SQLException {
        return DriverManager.getConnection(
                "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306) + "/t92016630426bdgc",
                "root", mysql.getPassword());
    }

    static Integer existenciasEnBase(long idArticulo) throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT cantidad FROM stock WHERE id_articulo = " + idArticulo);
            return rs.next() ? rs.getInt(1) : null;
        }
    }

    static String mensaje(HttpResponse<String> r) {
        return Json.lee(r.body()).get("mensaje").asText();
    }

    @Test
    void altaArticuloCreaExistenciasSinPedirToken() throws Exception {
        HttpResponse<String> r = post("/compras/alta_articulo", null, Map.of("id_articulo", 10, "cantidad", 25));

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        assertEquals(25, existenciasEnBase(10));
        usuarios.verify(0, postRequestedFor(urlEqualTo("/usuarios/valida_token")));
    }

    @Test
    void altaArticuloAceptaExistenciasInicialesEnCero() throws Exception {
        assertEquals(200, post("/compras/alta_articulo", null, Map.of("id_articulo", 11, "cantidad", 0)).statusCode());
        assertEquals(0, existenciasEnBase(11));
    }

    @Test
    void altaArticuloDuplicadoDevuelve400ConMensaje() throws Exception {
        assertEquals(200, post("/compras/alta_articulo", null, Map.of("id_articulo", 12, "cantidad", 5)).statusCode());

        HttpResponse<String> r = post("/compras/alta_articulo", null, Map.of("id_articulo", 12, "cantidad", 9));

        assertEquals(400, r.statusCode());
        assertEquals("El artículo ya tiene Existencias registradas", mensaje(r));
        assertEquals(5, existenciasEnBase(12));
    }

    @Test
    void altaArticuloSinCamposOCantidadInvalidaDevuelve400() throws Exception {
        HttpResponse<String> sinCantidad = post("/compras/alta_articulo", null, Map.of("id_articulo", 13));
        assertEquals(400, sinCantidad.statusCode());
        assertEquals("Faltan campos obligatorios: cantidad", mensaje(sinCantidad));

        HttpResponse<String> sinId = post("/compras/alta_articulo", null, Map.of("cantidad", 3));
        assertEquals(400, sinId.statusCode());
        assertEquals("Faltan campos obligatorios: id_articulo", mensaje(sinId));

        HttpResponse<String> negativa = post("/compras/alta_articulo", null, Map.of("id_articulo", 13, "cantidad", -1));
        assertEquals(400, negativa.statusCode());
        assertEquals("cantidad no puede ser negativa", mensaje(negativa));

        assertEquals(null, existenciasEnBase(13));
    }

    @Test
    void consultaExistenciasDevuelveLaCantidad() throws Exception {
        post("/compras/alta_articulo", null, Map.of("id_articulo", 20, "cantidad", 8));

        HttpResponse<String> r = post("/compras/consulta_existencias", TOKEN, Map.of("id_articulo", 20));

        assertEquals(200, r.statusCode());
        assertEquals(20, Json.lee(r.body()).get("id_articulo").asInt());
        assertEquals(8, Json.lee(r.body()).get("cantidad").asInt());
        usuarios.verify(postRequestedFor(urlEqualTo("/usuarios/valida_token"))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN)));
    }

    @Test
    void consultaExistenciasDeArticuloInexistenteDevuelve400() throws Exception {
        HttpResponse<String> r = post("/compras/consulta_existencias", TOKEN, Map.of("id_articulo", 999));

        assertEquals(400, r.statusCode());
        assertEquals("El artículo no tiene Existencias registradas", mensaje(r));
    }

    @Test
    void ajustaExistenciasFijaLaNuevaCantidad() throws Exception {
        post("/compras/alta_articulo", null, Map.of("id_articulo", 30, "cantidad", 8));

        HttpResponse<String> r = post("/compras/ajusta_existencias", TOKEN, Map.of("id_articulo", 30, "cantidad", 3));

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        assertEquals(3, existenciasEnBase(30));
    }

    @Test
    void ajustarAlMismoValorSigueSiendoExitoso() throws Exception {
        post("/compras/alta_articulo", null, Map.of("id_articulo", 31, "cantidad", 4));

        assertEquals(200, post("/compras/ajusta_existencias", TOKEN, Map.of("id_articulo", 31, "cantidad", 4)).statusCode());
    }

    @Test
    void ajustaExistenciasInvalidasDevuelve400() throws Exception {
        post("/compras/alta_articulo", null, Map.of("id_articulo", 32, "cantidad", 4));

        HttpResponse<String> negativa = post("/compras/ajusta_existencias", TOKEN, Map.of("id_articulo", 32, "cantidad", -5));
        assertEquals(400, negativa.statusCode());
        assertEquals(4, existenciasEnBase(32));

        HttpResponse<String> inexistente = post("/compras/ajusta_existencias", TOKEN, Map.of("id_articulo", 998, "cantidad", 5));
        assertEquals(400, inexistente.statusCode());
        assertEquals("El artículo no tiene Existencias registradas", mensaje(inexistente));
        assertEquals(null, existenciasEnBase(998));
    }

    @Test
    void peticionesExternasSinTokenDevuelven401() throws Exception {
        post("/compras/alta_articulo", null, Map.of("id_articulo", 40, "cantidad", 6));

        for (String operacion : new String[] {"consulta_existencias", "ajusta_existencias"}) {
            HttpResponse<String> r = post("/compras/" + operacion, null, Map.of("id_articulo", 40, "cantidad", 1));
            assertEquals(401, r.statusCode(), operacion);
            assertEquals("Token ausente o inválido", mensaje(r));
        }
        assertEquals(6, existenciasEnBase(40));
    }

    @Test
    void peticionesExternasConTokenInvalidoDevuelven401() throws Exception {
        post("/compras/alta_articulo", null, Map.of("id_articulo", 41, "cantidad", 6));

        for (String operacion : new String[] {"consulta_existencias", "ajusta_existencias"}) {
            HttpResponse<String> r = post("/compras/" + operacion, "tokenInvalido", Map.of("id_articulo", 41, "cantidad", 1));
            assertEquals(401, r.statusCode(), operacion);
        }
        assertEquals(6, existenciasEnBase(41));
    }

    @Test
    void usuariosCaidoDevuelve500SinDetallesInternos() throws Exception {
        usuarios.resetAll();
        usuarios.stubFor(WireMock.post(urlEqualTo("/usuarios/valida_token")).willReturn(aResponse().withStatus(503)));

        HttpResponse<String> r = post("/compras/consulta_existencias", TOKEN, Map.of("id_articulo", 1));

        assertEquals(500, r.statusCode());
        assertEquals("Error interno del servidor", mensaje(r));
        assertFalse(r.body().contains("valida_token"));
    }

    @Test
    void cuerpoNoJsonDevuelve400() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/compras/alta_articulo"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{no es json"))
                .build();

        HttpResponse<String> r = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(400, r.statusCode());
        assertTrue(mensaje(r).contains("JSON"));
    }

    static HttpResponse<String> post(String ruta, String token, Map<String, ?> cuerpo) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + ruta))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.escribe(new HashMap<>(cuerpo))));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
