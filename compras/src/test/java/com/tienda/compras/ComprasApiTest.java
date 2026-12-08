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
    static final String TOKEN_OTRO = "tokenOtroUsuario012345";

    static WireMockServer usuarios;
    static WireMockServer articulos;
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
        articulos = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        articulos.start();
        Config config = new Config(mysql.getHost(), mysql.getMappedPort(3306),
                "t92016630426bdgc", "root", mysql.getPassword(), false, "http://localhost:" + usuarios.port(),
                "http://localhost:" + articulos.port());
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
        if (articulos != null) articulos.stop();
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
                .atPriority(10)
                .willReturn(aResponse().withStatus(401)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"mensaje\":\"Token ausente o inválido\"}")));
        usuarios.stubFor(WireMock.post(urlEqualTo("/usuarios/valida_token"))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id_usuario\":7,\"email\":\"ana@correo.com\"}")));
        usuarios.stubFor(WireMock.post(urlEqualTo("/usuarios/valida_token"))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN_OTRO))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id_usuario\":8,\"email\":\"beto@correo.com\"}")));
        articulos.resetAll();
    }

    /** Simula articulos/consulta_articulo (con una foto, como el servicio real) para un Artículo. */
    static void stubArticulo(long id, String nombre, String precio) {
        articulos.stubFor(WireMock.post(urlEqualTo("/articulos/consulta_articulo"))
                .withRequestBody(WireMock.equalToJson("{\"id_articulo\":" + id + "}"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id_articulo\":" + id + ",\"nombre\":\"" + nombre + "\",\"descripcion\":\"d\","
                                + "\"precio\":" + precio + ",\"fotos\":[{\"id_foto\":1,\"foto\":\"QUJD\"}]}")));
    }

    static Integer cantidadEnCarrito(long idUsuario, long idArticulo) throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT cantidad FROM carrito_compra WHERE id_usuario = " + idUsuario
                    + " AND id_articulo = " + idArticulo);
            return rs.next() ? rs.getInt(1) : null;
        }
    }

    static void conExistencias(long id, int cantidad) throws Exception {
        assertEquals(200, post("/compras/alta_articulo", null, Map.of("id_articulo", id, "cantidad", cantidad)).statusCode());
    }

    @Test
    void agregaAlCarritoGuardaLaCantidadSinDescontarExistencias() throws Exception {
        conExistencias(50, 10);

        HttpResponse<String> r = post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 50, "cantidad", 4));

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        assertEquals(4, cantidadEnCarrito(7, 50));
        assertEquals(10, existenciasEnBase(50));
    }

    @Test
    void agregarMasQueLasExistenciasDevuelve400ConMensaje() throws Exception {
        conExistencias(51, 3);

        HttpResponse<String> r = post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 51, "cantidad", 4));

        assertEquals(400, r.statusCode());
        assertEquals("La cantidad solicitada excede las Existencias disponibles (3)", mensaje(r));
        assertEquals(null, cantidadEnCarrito(7, 51));
    }

    @Test
    void agregarElMismoArticuloSumaCantidadesYValidaElTotal() throws Exception {
        conExistencias(52, 5);
        assertEquals(200, post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 52, "cantidad", 3)).statusCode());

        assertEquals(200, post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 52, "cantidad", 2)).statusCode());
        assertEquals(5, cantidadEnCarrito(7, 52));

        HttpResponse<String> excede = post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 52, "cantidad", 1));
        assertEquals(400, excede.statusCode());
        assertEquals(5, cantidadEnCarrito(7, 52));
    }

    @Test
    void agregarConDatosInvalidosDevuelve400() throws Exception {
        conExistencias(53, 5);

        HttpResponse<String> sinCantidad = post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 53));
        assertEquals(400, sinCantidad.statusCode());
        assertEquals("Faltan campos obligatorios: cantidad", mensaje(sinCantidad));

        HttpResponse<String> sinId = post("/compras/agrega_al_carrito", TOKEN, Map.of("cantidad", 1));
        assertEquals(400, sinId.statusCode());
        assertEquals("Faltan campos obligatorios: id_articulo", mensaje(sinId));

        HttpResponse<String> cero = post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 53, "cantidad", 0));
        assertEquals(400, cero.statusCode());
        assertEquals("cantidad debe ser mayor a 0", mensaje(cero));

        HttpResponse<String> inexistente = post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 997, "cantidad", 1));
        assertEquals(400, inexistente.statusCode());
        assertEquals("El artículo no tiene Existencias registradas", mensaje(inexistente));
    }

    @Test
    void verCarritoMuestraNombrePrecioYCantidadConsultandoArticulos() throws Exception {
        conExistencias(60, 10);
        conExistencias(61, 10);
        stubArticulo(60, "Teclado", "199.50");
        stubArticulo(61, "Mouse", "80.00");
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 60, "cantidad", 2));
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 61, "cantidad", 1));

        HttpResponse<String> r = post("/compras/ver_carrito", TOKEN, Map.of());

        assertEquals(200, r.statusCode());
        var lista = Json.lee(r.body()).get("articulos");
        assertEquals(2, lista.size());
        assertEquals(60, lista.get(0).get("id_articulo").asInt());
        assertEquals("Teclado", lista.get(0).get("nombre").asText());
        assertEquals(0, new java.math.BigDecimal("199.50").compareTo(lista.get(0).get("precio").decimalValue()));
        assertEquals(2, lista.get(0).get("cantidad").asInt());
        assertEquals("Mouse", lista.get(1).get("nombre").asText());
        assertEquals(1, lista.get(1).get("cantidad").asInt());
        assertFalse(r.body().contains("QUJD"), "el Carrito no incluye las fotos");
        articulos.verify(WireMock.postRequestedFor(urlEqualTo("/articulos/consulta_articulo"))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN)));
    }

    @Test
    void verCarritoVacioDevuelveListaVacia() throws Exception {
        HttpResponse<String> r = post("/compras/ver_carrito", TOKEN, Map.of());

        assertEquals(200, r.statusCode());
        assertEquals(0, Json.lee(r.body()).get("articulos").size());
    }

    @Test
    void verCarritoConArticulosCaidoDevuelve500() throws Exception {
        conExistencias(62, 10);
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 62, "cantidad", 1));
        articulos.stubFor(WireMock.post(urlEqualTo("/articulos/consulta_articulo")).willReturn(aResponse().withStatus(503)));

        HttpResponse<String> r = post("/compras/ver_carrito", TOKEN, Map.of());

        assertEquals(500, r.statusCode());
        assertEquals("Error interno del servidor", mensaje(r));
    }

    @Test
    void quitaUnArticuloDelCarrito() throws Exception {
        conExistencias(70, 10);
        conExistencias(71, 10);
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 70, "cantidad", 1));
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 71, "cantidad", 1));

        HttpResponse<String> r = post("/compras/quita_del_carrito", TOKEN, Map.of("id_articulo", 70));

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        assertEquals(null, cantidadEnCarrito(7, 70));
        assertEquals(1, cantidadEnCarrito(7, 71));
    }

    @Test
    void quitarUnArticuloQueNoEstaEnElCarritoDevuelve400() throws Exception {
        HttpResponse<String> r = post("/compras/quita_del_carrito", TOKEN, Map.of("id_articulo", 72));

        assertEquals(400, r.statusCode());
        assertEquals("El artículo no está en el Carrito", mensaje(r));
    }

    @Test
    void vaciaElCarritoSoloDelUsuarioDelToken() throws Exception {
        conExistencias(80, 10);
        conExistencias(81, 10);
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 80, "cantidad", 1));
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 81, "cantidad", 2));
        post("/compras/agrega_al_carrito", TOKEN_OTRO, Map.of("id_articulo", 80, "cantidad", 3));

        HttpResponse<String> r = post("/compras/vacia_carrito", TOKEN, Map.of());

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        assertEquals(null, cantidadEnCarrito(7, 80));
        assertEquals(null, cantidadEnCarrito(7, 81));
        assertEquals(3, cantidadEnCarrito(8, 80));
    }

    @Test
    void cadaUsuarioSoloVeYModificaSuPropioCarrito() throws Exception {
        conExistencias(90, 10);
        stubArticulo(90, "Monitor", "1500.00");
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 90, "cantidad", 2));

        HttpResponse<String> ajeno = post("/compras/ver_carrito", TOKEN_OTRO, Map.of());
        assertEquals(200, ajeno.statusCode());
        assertEquals(0, Json.lee(ajeno.body()).get("articulos").size());

        // El id de usuario del cuerpo se ignora: el dueño es siempre el del token.
        HttpResponse<String> intento = post("/compras/quita_del_carrito", TOKEN_OTRO, Map.of("id_articulo", 90, "id_usuario", 7));
        assertEquals(400, intento.statusCode());
        post("/compras/vacia_carrito", TOKEN_OTRO, Map.of("id_usuario", 7));
        assertEquals(2, cantidadEnCarrito(7, 90));
    }

    @Test
    void finalizaCompraDescuentaExistenciasYVaciaElCarrito() throws Exception {
        conExistencias(100, 10);
        conExistencias(101, 5);
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 100, "cantidad", 4));
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 101, "cantidad", 5));
        post("/compras/agrega_al_carrito", TOKEN_OTRO, Map.of("id_articulo", 100, "cantidad", 1));

        HttpResponse<String> r = post("/compras/finaliza_compra", TOKEN, Map.of());

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        assertEquals(6, existenciasEnBase(100));
        assertEquals(0, existenciasEnBase(101));
        assertEquals(null, cantidadEnCarrito(7, 100));
        assertEquals(null, cantidadEnCarrito(7, 101));
        assertEquals(1, cantidadEnCarrito(8, 100));
    }

    @Test
    void finalizaCompraSinExistenciasSuficientesDevuelve400YNoCambiaNada() throws Exception {
        conExistencias(110, 10);
        conExistencias(111, 5);
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 110, "cantidad", 4));
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 111, "cantidad", 5));
        // El inventario real baja después de agregar al Carrito.
        post("/compras/ajusta_existencias", TOKEN, Map.of("id_articulo", 111, "cantidad", 2));

        HttpResponse<String> r = post("/compras/finaliza_compra", TOKEN, Map.of());

        assertEquals(400, r.statusCode());
        assertTrue(mensaje(r).contains("111"));
        assertEquals(10, existenciasEnBase(110));
        assertEquals(2, existenciasEnBase(111));
        assertEquals(4, cantidadEnCarrito(7, 110));
        assertEquals(5, cantidadEnCarrito(7, 111));
    }

    @Test
    void finalizaCompraConCarritoVacioDevuelve400ConMensaje() throws Exception {
        HttpResponse<String> r = post("/compras/finaliza_compra", TOKEN, Map.of());

        assertEquals(400, r.statusCode());
        assertEquals("El Carrito está vacío", mensaje(r));
    }

    @Test
    void finalizaCompraSinTokenOInvalidoDevuelve401() throws Exception {
        conExistencias(120, 3);
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 120, "cantidad", 1));

        assertEquals(401, post("/compras/finaliza_compra", null, Map.of()).statusCode());
        assertEquals(401, post("/compras/finaliza_compra", "tokenInvalido", Map.of()).statusCode());
        assertEquals(3, existenciasEnBase(120));
        assertEquals(1, cantidadEnCarrito(7, 120));
    }

    @Test
    void vaciaCarritoUsuarioEsInternoYNoPideToken() throws Exception {
        conExistencias(91, 10);
        post("/compras/agrega_al_carrito", TOKEN, Map.of("id_articulo", 91, "cantidad", 2));
        post("/compras/agrega_al_carrito", TOKEN_OTRO, Map.of("id_articulo", 91, "cantidad", 1));

        HttpResponse<String> r = post("/compras/vacia_carrito_usuario", null, Map.of("id_usuario", 7));

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        assertEquals(null, cantidadEnCarrito(7, 91));
        assertEquals(1, cantidadEnCarrito(8, 91));
        assertEquals(400, post("/compras/vacia_carrito_usuario", null, Map.of()).statusCode());
    }

    @Test
    void operacionesDelCarritoSinTokenOInvalidoDevuelven401() throws Exception {
        for (String operacion : new String[] {"agrega_al_carrito", "ver_carrito", "quita_del_carrito", "vacia_carrito"}) {
            for (String token : new String[] {null, "tokenInvalido"}) {
                HttpResponse<String> r = post("/compras/" + operacion, token, Map.of("id_articulo", 1, "cantidad", 1));
                assertEquals(401, r.statusCode(), operacion);
                assertEquals("Token ausente o inválido", mensaje(r));
            }
        }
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
