package com.tienda.usuarios;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.glassfish.grizzly.http.server.HttpServer;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;

/** Seam único: la API HTTP del servicio sobre un MySQL real en Testcontainers. */
class UsuariosApiTest {

    static MySQLContainer<?> mysql;
    static HttpServer server;
    static String baseUrl;
    static final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @BeforeAll
    static void arranca() throws IOException {
        mysql = new MySQLContainer<>("mysql:8.0")
                .withUsername("root")
                .withInitScript("sql/usuarios.sql");
        mysql.start();
        Config config = new Config(mysql.getHost(), mysql.getMappedPort(3306),
                "t92016630426bdgu", "root", mysql.getPassword(), false);
        int puerto;
        try (ServerSocket socket = new ServerSocket(0)) {
            puerto = socket.getLocalPort();
        }
        baseUrl = "http://localhost:" + puerto;
        server = GrizzlyHttpServerFactory.createHttpServer(URI.create(baseUrl), new UsuariosApplication(config));
    }

    @AfterAll
    static void detiene() {
        if (server != null) server.shutdownNow();
        if (mysql != null) mysql.stop();
    }

    @BeforeEach
    void limpiaBase() throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            s.execute("DELETE FROM fotos_usuarios");
            s.execute("DELETE FROM usuarios");
        }
    }

    static Connection conexion() throws SQLException {
        return DriverManager.getConnection(
                "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306) + "/t92016630426bdgu",
                "root", mysql.getPassword());
    }

    @Test
    void registraUsuarioConCamposObligatorios() throws Exception {
        HttpResponse<String> r = post("/usuarios/alta_usuario", null, Map.of(
                "email", "ana@correo.com",
                "password", "secreta123",
                "nombre", "Ana",
                "apellido_paterno", "Lopez",
                "fecha_nacimiento", "2000-05-17"));

        assertEquals(200, r.statusCode());
    }

    static Map<String, Object> usuario(String email) {
        Map<String, Object> m = new HashMap<>();
        m.put("email", email);
        m.put("password", "secreta123");
        m.put("nombre", "Ana");
        m.put("apellido_paterno", "Lopez");
        m.put("fecha_nacimiento", "2000-05-17");
        return m;
    }

    static String mensaje(HttpResponse<String> r) {
        return Json.lee(r.body()).get("mensaje").asText();
    }

    static String loguea(String email) throws Exception {
        HttpResponse<String> r = post("/usuarios/login", null, Map.of("email", email, "password", "secreta123"));
        assertEquals(200, r.statusCode());
        return Json.lee(r.body()).get("token").asText();
    }

    @Test
    void registroGuardaPasswordConBcryptYFotoOpcional() throws Exception {
        byte[] foto = {1, 2, 3, 4, 5};
        Map<String, Object> cuerpo = usuario("foto@correo.com");
        cuerpo.put("foto", Base64.getEncoder().encodeToString(foto));

        assertEquals(200, post("/usuarios/alta_usuario", null, cuerpo).statusCode());

        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT password FROM usuarios WHERE email = 'foto@correo.com'");
            assertTrue(rs.next());
            assertTrue(rs.getString(1).startsWith("$2"), "la contraseña debe ser un hash bcrypt");
            assertNotEquals("secreta123", rs.getString(1));
            rs = s.executeQuery("SELECT foto FROM fotos_usuarios");
            assertTrue(rs.next());
            assertArrayEquals(foto, rs.getBytes(1));
        }
    }

    @Test
    void emailDuplicadoDevuelve400ConMensaje() throws Exception {
        assertEquals(200, post("/usuarios/alta_usuario", null, usuario("dup@correo.com")).statusCode());

        HttpResponse<String> r = post("/usuarios/alta_usuario", null, usuario("dup@correo.com"));

        assertEquals(400, r.statusCode());
        assertEquals("El email ya está registrado", mensaje(r));
    }

    @Test
    void camposFaltantesDevuelven400IndicandoCuales() throws Exception {
        Map<String, Object> cuerpo = usuario("falta@correo.com");
        cuerpo.remove("nombre");
        cuerpo.remove("fecha_nacimiento");

        HttpResponse<String> r = post("/usuarios/alta_usuario", null, cuerpo);

        assertEquals(400, r.statusCode());
        assertEquals("Faltan campos obligatorios: nombre, fecha_nacimiento", mensaje(r));
    }

    @Test
    void loginValidoGeneraTokenDe20CaracteresYReemplazaElAnterior() throws Exception {
        post("/usuarios/alta_usuario", null, usuario("login@correo.com"));

        String primero = loguea("login@correo.com");
        String segundo = loguea("login@correo.com");

        assertEquals(20, primero.length());
        assertEquals(20, segundo.length());
        assertNotEquals(primero, segundo);
        assertEquals(401, post("/usuarios/logout", primero, Map.of()).statusCode());
        assertEquals(200, post("/usuarios/logout", segundo, Map.of()).statusCode());
    }

    @Test
    void loginInvalidoDevuelveErrorClaro() throws Exception {
        post("/usuarios/alta_usuario", null, usuario("malo@correo.com"));

        HttpResponse<String> malaPassword = post("/usuarios/login", null,
                Map.of("email", "malo@correo.com", "password", "otra"));
        HttpResponse<String> noExiste = post("/usuarios/login", null,
                Map.of("email", "nadie@correo.com", "password", "secreta123"));

        assertEquals(400, malaPassword.statusCode());
        assertEquals("Email o contraseña incorrectos", mensaje(malaPassword));
        assertEquals(400, noExiste.statusCode());
        assertEquals("Email o contraseña incorrectos", mensaje(noExiste));
    }

    @Test
    void logoutBorraElTokenYDejaDeSerValido() throws Exception {
        post("/usuarios/alta_usuario", null, usuario("salir@correo.com"));
        String token = loguea("salir@correo.com");

        assertEquals(200, post("/usuarios/logout", token, Map.of()).statusCode());

        assertEquals(401, post("/usuarios/logout", token, Map.of()).statusCode());
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT token FROM usuarios WHERE email = 'salir@correo.com'");
            assertTrue(rs.next());
            assertEquals(null, rs.getString(1));
        }
    }

    @Test
    void logoutSinTokenODeTokenInventadoDevuelve401() throws Exception {
        assertEquals(401, post("/usuarios/logout", null, Map.of()).statusCode());
        assertEquals(401, post("/usuarios/logout", "inventado", Map.of()).statusCode());
    }

    @Test
    void jsonMalformadoDevuelve400() throws Exception {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(baseUrl + "/usuarios/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{no es json")).build(), HttpResponse.BodyHandlers.ofString());

        assertEquals(400, r.statusCode());
    }

    @Test
    void contentTypeQueNoEsJsonDevuelve415ConMensajeClaro() throws Exception {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(baseUrl + "/usuarios/login"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());

        assertEquals(415, r.statusCode());
        assertEquals("El Content-Type debe ser application/json", mensaje(r));
    }

    @Test
    void metodoQueNoEsPostDevuelve405ConMensajeClaro() throws Exception {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(baseUrl + "/usuarios/login"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());

        assertEquals(405, r.statusCode());
        assertEquals("Método no permitido: usa POST", mensaje(r));
    }

    @Test
    void jsonInvalidoDevuelveMensajeJsonSinDetallesDelParser() throws Exception {
        HttpResponse<String> mal = http.send(HttpRequest.newBuilder(URI.create(baseUrl + "/usuarios/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{no es json")).build(), HttpResponse.BodyHandlers.ofString());
        Map<String, Object> cuerpo = usuario("tel@correo.com");
        cuerpo.put("telefono", "55 1234");
        HttpResponse<String> tipo = post("/usuarios/alta_usuario", null, cuerpo);

        assertEquals(400, mal.statusCode());
        assertEquals("El cuerpo de la solicitud no es un JSON válido", mensaje(mal));
        assertEquals(400, tipo.statusCode());
        assertEquals("El cuerpo de la solicitud no es un JSON válido", mensaje(tipo));
    }

    @Test
    void generoDeMasDeUnCaracterDevuelve400() throws Exception {
        Map<String, Object> cuerpo = usuario("gen@correo.com");
        cuerpo.put("genero", "Femenino");

        HttpResponse<String> r = post("/usuarios/alta_usuario", null, cuerpo);

        assertEquals(400, r.statusCode());
        assertEquals("genero debe ser un solo caracter", mensaje(r));
    }

    static HttpResponse<String> post(String ruta, String token, Map<String, ?> cuerpo) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + ruta))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.escribe(cuerpo)));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
