package com.tienda.articulos;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.io.IOException;
import java.math.BigDecimal;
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
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.glassfish.grizzly.http.server.HttpServer;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;

/** Seam único: la API HTTP del servicio sobre MySQL real; usuarios y compras se simulan con WireMock. */
class ArticulosApiTest {

    static final String TOKEN = "tokenValido0123456789";
    static final byte[] FOTO_1 = {1, 2, 3, 4};
    static final byte[] FOTO_2 = {9, 8, 7};

    static MySQLContainer<?> mysql;
    static WireMockServer usuarios;
    static WireMockServer compras;
    static HttpServer server;
    static String baseUrl;
    static final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @BeforeAll
    static void arranca() throws IOException {
        mysql = new MySQLContainer<>("mysql:8.0")
                .withUsername("root")
                .withInitScript("sql/articulos.sql");
        mysql.start();
        usuarios = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        usuarios.start();
        compras = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        compras.start();
        Config config = new Config(mysql.getHost(), mysql.getMappedPort(3306), "t92016630426bdga", "root",
                mysql.getPassword(), false, "http://localhost:" + usuarios.port(), "http://localhost:" + compras.port());
        int puerto;
        try (ServerSocket socket = new ServerSocket(0)) {
            puerto = socket.getLocalPort();
        }
        baseUrl = "http://localhost:" + puerto;
        server = GrizzlyHttpServerFactory.createHttpServer(URI.create(baseUrl), new ArticulosApplication(config));
    }

    @AfterAll
    static void detiene() {
        if (server != null) server.shutdownNow();
        if (usuarios != null) usuarios.stop();
        if (compras != null) compras.stop();
        if (mysql != null) mysql.stop();
    }

    @BeforeEach
    void preparaEscenario() throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            s.execute("DELETE FROM fotos_articulos");
            s.execute("DELETE FROM stock");
        }
        usuarios.resetAll();
        usuarios.stubFor(WireMock.post(urlEqualTo("/usuarios/valida_token"))
                .willReturn(aResponse().withStatus(401)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"mensaje\":\"Token ausente o inválido\"}")));
        usuarios.stubFor(WireMock.post(urlEqualTo("/usuarios/valida_token"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + TOKEN))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id_usuario\":7,\"email\":\"ana@correo.com\"}")));
        compras.resetAll();
        compras.stubFor(WireMock.post(urlEqualTo("/compras/alta_articulo"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"mensaje\":\"OK\"}")));
    }

    static Connection conexion() throws SQLException {
        return DriverManager.getConnection(
                "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306) + "/t92016630426bdga",
                "root", mysql.getPassword());
    }

    static int cuenta(String tabla) throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + tabla);
            rs.next();
            return rs.getInt(1);
        }
    }

    static String mensaje(HttpResponse<String> r) {
        return Json.lee(r.body()).get("mensaje").asText();
    }

    static String b64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    static Map<String, Object> articulo() {
        Map<String, Object> m = new HashMap<>();
        m.put("nombre", "Teclado");
        m.put("descripcion", "Teclado mecánico");
        m.put("precio", new BigDecimal("1299.50"));
        m.put("cantidad", 15);
        m.put("fotos", List.of(b64(FOTO_1), b64(FOTO_2)));
        return m;
    }

    @Test
    void altaGuardaArticuloYFotosEInvocaComprasConElIdGenerado() throws Exception {
        HttpResponse<String> r = post("/articulos/alta_articulo", TOKEN, articulo());

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        long id;
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT id_articulo, nombre, descripcion, precio FROM stock");
            rs.next();
            id = rs.getLong("id_articulo");
            assertEquals("Teclado", rs.getString("nombre"));
            assertEquals("Teclado mecánico", rs.getString("descripcion"));
            assertEquals(new BigDecimal("1299.50"), rs.getBigDecimal("precio"));
            ResultSet fotos = s.executeQuery("SELECT foto FROM fotos_articulos WHERE id_articulo = " + id
                    + " ORDER BY id_foto");
            fotos.next();
            assertArrayEquals(FOTO_1, fotos.getBytes(1));
            fotos.next();
            assertArrayEquals(FOTO_2, fotos.getBytes(1));
        }
        compras.verify(1, postRequestedFor(urlEqualTo("/compras/alta_articulo"))
                .withRequestBody(equalToJson("{\"id_articulo\":" + id + ",\"cantidad\":15}")));
    }

    @Test
    void siComprasFallaHaceRollbackYDevuelve400ConSuMensaje() throws Exception {
        compras.stubFor(WireMock.post(urlEqualTo("/compras/alta_articulo"))
                .willReturn(aResponse().withStatus(400)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"mensaje\":\"El artículo ya tiene Existencias registradas\"}")));

        HttpResponse<String> r = post("/articulos/alta_articulo", TOKEN, articulo());

        assertEquals(400, r.statusCode());
        assertEquals("El artículo ya tiene Existencias registradas", mensaje(r));
        assertEquals(0, cuenta("stock"));
        assertEquals(0, cuenta("fotos_articulos"));
    }

    @Test
    void siComprasRespondeConErrorInternoTambienHaceRollbackYDevuelve400() throws Exception {
        compras.stubFor(WireMock.post(urlEqualTo("/compras/alta_articulo"))
                .willReturn(aResponse().withStatus(500)));

        HttpResponse<String> r = post("/articulos/alta_articulo", TOKEN, articulo());

        assertEquals(400, r.statusCode());
        assertEquals(0, cuenta("stock"));
        assertEquals(0, cuenta("fotos_articulos"));
    }

    @Test
    void siComprasEstaCaidoHaceRollbackYDevuelve400() throws Exception {
        compras.stop();
        try {
            HttpResponse<String> r = post("/articulos/alta_articulo", TOKEN, articulo());

            assertEquals(400, r.statusCode());
            assertEquals(0, cuenta("stock"));
            assertEquals(0, cuenta("fotos_articulos"));
        } finally {
            compras.start();
        }
    }

    @Test
    void sinTokenOTokenInvalidoDevuelve401SinTocarLaBaseNiCompras() throws Exception {
        assertEquals(401, post("/articulos/alta_articulo", null, articulo()).statusCode());
        assertEquals(401, post("/articulos/alta_articulo", "tokenInvalido", articulo()).statusCode());

        assertEquals(0, cuenta("stock"));
        compras.verify(0, postRequestedFor(urlEqualTo("/compras/alta_articulo")));
    }

    @Test
    void camposFaltantesDevuelve400IndicandoCualesSinGuardarNada() throws Exception {
        Map<String, Object> cuerpo = articulo();
        cuerpo.remove("nombre");
        cuerpo.remove("fotos");

        HttpResponse<String> r = post("/articulos/alta_articulo", TOKEN, cuerpo);

        assertEquals(400, r.statusCode());
        assertEquals("Faltan campos obligatorios: nombre, fotos", mensaje(r));
        assertEquals(0, cuenta("stock"));
        compras.verify(0, postRequestedFor(urlEqualTo("/compras/alta_articulo")));
    }

    @Test
    void valoresInvalidosDevuelven400() throws Exception {
        Map<String, Object> precioNegativo = articulo();
        precioNegativo.put("precio", -1);
        assertEquals("precio no puede ser negativo", mensaje(post("/articulos/alta_articulo", TOKEN, precioNegativo)));

        Map<String, Object> tresDecimales = articulo();
        tresDecimales.put("precio", new BigDecimal("10.123"));
        assertEquals("precio debe tener máximo dos decimales",
                mensaje(post("/articulos/alta_articulo", TOKEN, tresDecimales)));

        Map<String, Object> cantidadNegativa = articulo();
        cantidadNegativa.put("cantidad", -3);
        assertEquals("cantidad no puede ser negativa",
                mensaje(post("/articulos/alta_articulo", TOKEN, cantidadNegativa)));

        Map<String, Object> fotoMala = articulo();
        fotoMala.put("fotos", List.of("%%%no-es-base64"));
        HttpResponse<String> r = post("/articulos/alta_articulo", TOKEN, fotoMala);
        assertEquals(400, r.statusCode());
        assertEquals("Las fotos deben estar en Base64 válido", mensaje(r));

        assertEquals(0, cuenta("stock"));
    }

    @Test
    void cuerpoQueNoEsJsonDevuelve400() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/articulos/alta_articulo"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + TOKEN)
                .POST(HttpRequest.BodyPublishers.ofString("{no es json"))
                .build();

        HttpResponse<String> r = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(400, r.statusCode());
    }

    @Test
    void siUsuariosFallaDevuelve500SinDetallesInternos() throws Exception {
        usuarios.stubFor(WireMock.post(urlEqualTo("/usuarios/valida_token"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + TOKEN))
                .atPriority(1)
                .willReturn(aResponse().withStatus(503)));

        HttpResponse<String> r = post("/articulos/alta_articulo", TOKEN, articulo());

        assertEquals(500, r.statusCode());
        assertEquals("Error interno del servidor", mensaje(r));
    }

    static long insertaArticulo(String nombre, String descripcion, String precio, byte[]... fotos)
            throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            s.executeUpdate("INSERT INTO stock (nombre, descripcion, precio) VALUES ('" + nombre + "','"
                    + descripcion + "'," + precio + ")", Statement.RETURN_GENERATED_KEYS);
            ResultSet keys = s.getGeneratedKeys();
            keys.next();
            long id = keys.getLong(1);
            for (byte[] foto : fotos) {
                try (java.sql.PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO fotos_articulos (foto, id_articulo) VALUES (?,?)")) {
                    ps.setBytes(1, foto);
                    ps.setLong(2, id);
                    ps.executeUpdate();
                }
            }
            return id;
        }
    }

    static List<String> nombres(HttpResponse<String> r) {
        List<String> resultado = new java.util.ArrayList<>();
        Json.lee(r.body()).forEach(a -> resultado.add(a.get("nombre").asText()));
        return resultado;
    }

    @Test
    void consultaArticuloDevuelveDatosYFotos() throws Exception {
        long id = insertaArticulo("Teclado", "Teclado mecánico", "1299.50", FOTO_1, FOTO_2);

        HttpResponse<String> r = post("/articulos/consulta_articulo", TOKEN, Map.of("id_articulo", id));

        assertEquals(200, r.statusCode());
        var json = Json.lee(r.body());
        assertEquals(id, json.get("id_articulo").asLong());
        assertEquals("Teclado", json.get("nombre").asText());
        assertEquals("Teclado mecánico", json.get("descripcion").asText());
        assertTrue(r.body().contains("\"precio\":1299.50"), r.body());
        assertEquals(2, json.get("fotos").size());
        assertArrayEquals(FOTO_1, Base64.getDecoder().decode(json.get("fotos").get(0).get("foto").asText()));
        assertArrayEquals(FOTO_2, Base64.getDecoder().decode(json.get("fotos").get(1).get("foto").asText()));
        assertEquals(idsFotos(id), List.of(json.get("fotos").get(0).get("id_foto").asLong(),
                json.get("fotos").get(1).get("id_foto").asLong()));
    }

    @Test
    void consultaArticuloInexistenteODatosInvalidosDevuelve400() throws Exception {
        HttpResponse<String> inexistente = post("/articulos/consulta_articulo", TOKEN, Map.of("id_articulo", 999));
        assertEquals(400, inexistente.statusCode());
        assertEquals("El artículo no existe", mensaje(inexistente));

        HttpResponse<String> sinId = post("/articulos/consulta_articulo", TOKEN, Map.of());
        assertEquals(400, sinId.statusCode());
        assertEquals("Faltan campos obligatorios: id_articulo", mensaje(sinId));
    }

    @Test
    void listaArticulosDevuelveElCatalogoSinFotos() throws Exception {
        insertaArticulo("Teclado", "Mecánico", "10.00", FOTO_1);
        insertaArticulo("Ratón", "Inalámbrico", "5.25");

        HttpResponse<String> r = post("/articulos/lista_articulos", TOKEN, Map.of());

        assertEquals(200, r.statusCode());
        assertEquals(List.of("Teclado", "Ratón"), nombres(r));
        assertTrue(r.body().contains("\"precio\":5.25"), r.body());
    }

    @Test
    void listaArticulosSinArticulosDevuelveListaVacia() throws Exception {
        HttpResponse<String> r = post("/articulos/lista_articulos", TOKEN, Map.of());

        assertEquals(200, r.statusCode());
        assertEquals(0, Json.lee(r.body()).size());
    }

    @Test
    void buscaPorTextoEnNombreODescripcionSinDistinguirMayusculas() throws Exception {
        insertaArticulo("Teclado", "Mecánico RGB", "10.00");
        insertaArticulo("Ratón", "Con teclado numérico integrado", "5.00");
        insertaArticulo("Monitor", "Pantalla 24 pulgadas", "99.00");

        HttpResponse<String> r = post("/articulos/busca_articulos", TOKEN, Map.of("texto", "TECLADO"));

        assertEquals(200, r.statusCode());
        assertEquals(List.of("Teclado", "Ratón"), nombres(r));
        assertEquals(List.of(), nombres(post("/articulos/busca_articulos", TOKEN, Map.of("texto", "impresora"))));
    }

    @Test
    void buscaTrataLosComodinesLikeComoTextoLiteral() throws Exception {
        insertaArticulo("Cable 50% algodón", "Largo", "3.00");
        insertaArticulo("Cable normal", "Corto", "2.00");

        assertEquals(List.of("Cable 50% algodón"),
                nombres(post("/articulos/busca_articulos", TOKEN, Map.of("texto", "50%"))));
        assertEquals(List.of(), nombres(post("/articulos/busca_articulos", TOKEN, Map.of("texto", "_"))));
    }

    @Test
    void buscaSinTextoDevuelve400() throws Exception {
        HttpResponse<String> r = post("/articulos/busca_articulos", TOKEN, Map.of("texto", "  "));

        assertEquals(400, r.statusCode());
        assertEquals("Faltan campos obligatorios: texto", mensaje(r));
    }

    @Test
    void consultaListadoYBusquedaRequierenTokenValido() throws Exception {
        long id = insertaArticulo("Teclado", "Mecánico", "10.00");

        for (String ruta : List.of("consulta_articulo", "lista_articulos", "busca_articulos")) {
            Map<String, Object> cuerpo = Map.of("id_articulo", id, "texto", "Tec");
            assertEquals(401, post("/articulos/" + ruta, null, cuerpo).statusCode(), ruta);
            assertEquals(401, post("/articulos/" + ruta, "tokenInvalido", cuerpo).statusCode(), ruta);
        }
    }

    static List<Long> idsFotos(long idArticulo) throws SQLException {
        List<Long> ids = new java.util.ArrayList<>();
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT id_foto FROM fotos_articulos WHERE id_articulo = " + idArticulo
                    + " ORDER BY id_foto");
            while (rs.next()) ids.add(rs.getLong(1));
        }
        return ids;
    }

    static Map<String, Object> modificacion(long id) {
        Map<String, Object> m = new HashMap<>();
        m.put("id_articulo", id);
        m.put("nombre", "Teclado RGB");
        m.put("descripcion", "Con luces");
        m.put("precio", new BigDecimal("1500.00"));
        return m;
    }

    @Test
    void modificaNombreDescripcionYPrecioSinTocarLasFotos() throws Exception {
        long id = insertaArticulo("Teclado", "Mecánico", "10.00", FOTO_1);

        HttpResponse<String> r = post("/articulos/modifica_articulo", TOKEN, modificacion(id));

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        var consulta = Json.lee(post("/articulos/consulta_articulo", TOKEN, Map.of("id_articulo", id)).body());
        assertEquals("Teclado RGB", consulta.get("nombre").asText());
        assertEquals("Con luces", consulta.get("descripcion").asText());
        assertEquals(1500.0, consulta.get("precio").asDouble());
        assertEquals(1, consulta.get("fotos").size());
    }

    @Test
    void modificaConLosMismosDatosDevuelve200() throws Exception {
        long id = insertaArticulo("Teclado RGB", "Con luces", "1500.00");

        assertEquals(200, post("/articulos/modifica_articulo", TOKEN, modificacion(id)).statusCode());
    }

    @Test
    void modificaValidaCamposYExistencia() throws Exception {
        long id = insertaArticulo("Teclado", "Mecánico", "10.00");

        HttpResponse<String> inexistente = post("/articulos/modifica_articulo", TOKEN, modificacion(999));
        assertEquals(400, inexistente.statusCode());
        assertEquals("El artículo no existe", mensaje(inexistente));

        Map<String, Object> faltan = modificacion(id);
        faltan.remove("nombre");
        faltan.remove("precio");
        assertEquals("Faltan campos obligatorios: nombre, precio",
                mensaje(post("/articulos/modifica_articulo", TOKEN, faltan)));

        Map<String, Object> sinId = modificacion(id);
        sinId.remove("id_articulo");
        assertEquals("Faltan campos obligatorios: id_articulo",
                mensaje(post("/articulos/modifica_articulo", TOKEN, sinId)));

        Map<String, Object> negativo = modificacion(id);
        negativo.put("precio", -5);
        assertEquals("precio no puede ser negativo", mensaje(post("/articulos/modifica_articulo", TOKEN, negativo)));

        Map<String, Object> decimales = modificacion(id);
        decimales.put("precio", new BigDecimal("1.999"));
        assertEquals("precio debe tener máximo dos decimales",
                mensaje(post("/articulos/modifica_articulo", TOKEN, decimales)));

        Map<String, Object> largo = modificacion(id);
        largo.put("nombre", "x".repeat(101));
        assertEquals("nombre no puede exceder 100 caracteres",
                mensaje(post("/articulos/modifica_articulo", TOKEN, largo)));

        var consulta = Json.lee(post("/articulos/consulta_articulo", TOKEN, Map.of("id_articulo", id)).body());
        assertEquals("Teclado", consulta.get("nombre").asText());
    }

    @Test
    void agregaFotoAUnArticuloExistente() throws Exception {
        long id = insertaArticulo("Teclado", "Mecánico", "10.00", FOTO_1);

        HttpResponse<String> r = post("/articulos/agrega_foto", TOKEN, Map.of("id_articulo", id, "foto", b64(FOTO_2)));

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        var fotos = Json.lee(post("/articulos/consulta_articulo", TOKEN, Map.of("id_articulo", id)).body())
                .get("fotos");
        assertEquals(2, fotos.size());
        assertArrayEquals(FOTO_2, Base64.getDecoder().decode(fotos.get(1).get("foto").asText()));
    }

    @Test
    void agregaFotoValidaArticuloYFoto() throws Exception {
        long id = insertaArticulo("Teclado", "Mecánico", "10.00");

        HttpResponse<String> inexistente = post("/articulos/agrega_foto", TOKEN,
                Map.of("id_articulo", 999, "foto", b64(FOTO_1)));
        assertEquals(400, inexistente.statusCode());
        assertEquals("El artículo no existe", mensaje(inexistente));

        assertEquals("Faltan campos obligatorios: foto",
                mensaje(post("/articulos/agrega_foto", TOKEN, Map.of("id_articulo", id))));
        assertEquals("La foto debe estar en Base64 válido",
                mensaje(post("/articulos/agrega_foto", TOKEN, Map.of("id_articulo", id, "foto", "%%%"))));
        assertEquals(0, cuenta("fotos_articulos"));
    }

    @Test
    void quitaFotoDeUnArticulo() throws Exception {
        long id = insertaArticulo("Teclado", "Mecánico", "10.00", FOTO_1, FOTO_2);
        List<Long> fotos = idsFotos(id);

        HttpResponse<String> r = post("/articulos/quita_foto", TOKEN, Map.of("id_articulo", id, "id_foto", fotos.get(0)));

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        assertEquals(List.of(fotos.get(1)), idsFotos(id));
    }

    @Test
    void quitaFotoInexistenteOAjenaDevuelve400SinBorrarNada() throws Exception {
        long id = insertaArticulo("Teclado", "Mecánico", "10.00", FOTO_1);
        long otro = insertaArticulo("Ratón", "Inalámbrico", "5.00", FOTO_2);
        long fotoDeOtro = idsFotos(otro).get(0);

        HttpResponse<String> ajena = post("/articulos/quita_foto", TOKEN, Map.of("id_articulo", id, "id_foto", fotoDeOtro));
        assertEquals(400, ajena.statusCode());
        assertEquals("La foto no existe en el artículo", mensaje(ajena));
        assertEquals(400, post("/articulos/quita_foto", TOKEN, Map.of("id_articulo", id, "id_foto", 9999)).statusCode());
        assertEquals("Faltan campos obligatorios: id_foto",
                mensaje(post("/articulos/quita_foto", TOKEN, Map.of("id_articulo", id))));
        assertEquals(2, cuenta("fotos_articulos"));
    }

    @Test
    void modificarYGestionarFotosRequierenTokenValido() throws Exception {
        long id = insertaArticulo("Teclado", "Mecánico", "10.00", FOTO_1);
        long foto = idsFotos(id).get(0);
        Map<String, Object> cuerpo = modificacion(id);
        cuerpo.put("foto", b64(FOTO_2));
        cuerpo.put("id_foto", foto);

        for (String ruta : List.of("modifica_articulo", "agrega_foto", "quita_foto")) {
            assertEquals(401, post("/articulos/" + ruta, null, cuerpo).statusCode(), ruta);
            assertEquals(401, post("/articulos/" + ruta, "tokenInvalido", cuerpo).statusCode(), ruta);
        }
        assertEquals(List.of(foto), idsFotos(id));
        var consulta = Json.lee(post("/articulos/consulta_articulo", TOKEN, Map.of("id_articulo", id)).body());
        assertEquals("Teclado", consulta.get("nombre").asText());
    }

    static HttpResponse<String> post(String ruta, String token, Map<String, ?> cuerpo) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + ruta))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.escribe(new HashMap<>(cuerpo))));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
