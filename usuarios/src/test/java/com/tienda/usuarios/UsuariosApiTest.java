package com.tienda.usuarios;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.Fault;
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

/** Seam único: la API HTTP del servicio sobre MySQL real; el servicio de compras se simula con WireMock. */
class UsuariosApiTest {

    static MySQLContainer<?> mysql;
    static WireMockServer compras;
    static HttpServer server;
    static String baseUrl;
    static final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @BeforeAll
    static void arranca() throws IOException {
        mysql = new MySQLContainer<>("mysql:8.0")
                .withUsername("root")
                .withInitScript("sql/usuarios.sql");
        mysql.start();
        compras = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        compras.start();
        Config config = new Config(mysql.getHost(), mysql.getMappedPort(3306),
                "t92016630426bdgu", "root", mysql.getPassword(), false, "http://localhost:" + compras.port());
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
        if (compras != null) compras.stop();
        if (mysql != null) mysql.stop();
    }

    @BeforeEach
    void limpiaBase() throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            s.execute("DELETE FROM fotos_usuarios");
            s.execute("DELETE FROM usuarios");
        }
        compras.resetAll();
    }

    static void comprasVaciaCarritoBien() {
        compras.stubFor(WireMock.post(urlEqualTo("/compras/vacia_carrito_usuario"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"mensaje\":\"OK\"}")));
    }

    static int usuariosEnBase(String email) throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM usuarios WHERE email = '" + email + "'");
            rs.next();
            return rs.getInt(1);
        }
    }

    static int fotosEnBase() throws SQLException {
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM fotos_usuarios");
            rs.next();
            return rs.getInt(1);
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

    static String registraYLoguea(String email) throws Exception {
        assertEquals(200, post("/usuarios/alta_usuario", null, usuario(email)).statusCode());
        return loguea(email);
    }

    @Test
    void consultaPerfilDevuelveDatosYFotoDelDueno() throws Exception {
        byte[] foto = {9, 8, 7};
        Map<String, Object> cuerpo = usuario("perfil@correo.com");
        cuerpo.put("apellido_materno", "Perez");
        cuerpo.put("telefono", 5512345678L);
        cuerpo.put("genero", "F");
        cuerpo.put("foto", Base64.getEncoder().encodeToString(foto));
        post("/usuarios/alta_usuario", null, cuerpo);
        String token = loguea("perfil@correo.com");
        registraYLoguea("otro@correo.com");

        HttpResponse<String> r = post("/usuarios/consulta_usuario", token, Map.of());

        assertEquals(200, r.statusCode());
        var json = Json.lee(r.body());
        assertEquals("perfil@correo.com", json.get("email").asText());
        assertEquals("Ana", json.get("nombre").asText());
        assertEquals("Lopez", json.get("apellido_paterno").asText());
        assertEquals("Perez", json.get("apellido_materno").asText());
        assertEquals("2000-05-17", json.get("fecha_nacimiento").asText());
        assertEquals(5512345678L, json.get("telefono").asLong());
        assertEquals("F", json.get("genero").asText());
        assertEquals(Base64.getEncoder().encodeToString(foto), json.get("foto").asText());
        assertTrue(!json.has("password") && !json.has("token"), "no debe exponer password ni token");
    }

    @Test
    void consultaPerfilSinFotoDevuelveFotoNula() throws Exception {
        String token = registraYLoguea("sinfoto@correo.com");

        var json = Json.lee(post("/usuarios/consulta_usuario", token, Map.of()).body());

        assertTrue(json.get("foto").isNull());
    }

    @Test
    void consultaPerfilSinTokenOInvalidoDevuelve401() throws Exception {
        assertEquals(401, post("/usuarios/consulta_usuario", null, Map.of()).statusCode());
        assertEquals(401, post("/usuarios/consulta_usuario", "inventado", Map.of()).statusCode());
    }

    @Test
    void validaTokenDevuelveElUsuarioAsociado() throws Exception {
        String token = registraYLoguea("valida@correo.com");

        HttpResponse<String> r = post("/usuarios/valida_token", token, Map.of());

        assertEquals(200, r.statusCode());
        var json = Json.lee(r.body());
        assertEquals("valida@correo.com", json.get("email").asText());
        assertTrue(json.get("id_usuario").asLong() > 0);
    }

    @Test
    void validaTokenInvalidoOTrasLogoutDevuelve401() throws Exception {
        String token = registraYLoguea("cerrada@correo.com");
        post("/usuarios/logout", token, Map.of());

        assertEquals(401, post("/usuarios/valida_token", token, Map.of()).statusCode());
        assertEquals(401, post("/usuarios/valida_token", null, Map.of()).statusCode());
    }

    static Map<String, Object> cambios() {
        Map<String, Object> m = new HashMap<>();
        m.put("nombre", "Maria");
        m.put("apellido_paterno", "Gomez");
        m.put("apellido_materno", "Ruiz");
        m.put("fecha_nacimiento", "1999-01-31");
        m.put("telefono", 5598765432L);
        m.put("genero", "M");
        return m;
    }

    static com.fasterxml.jackson.databind.JsonNode perfil(String token) throws Exception {
        return Json.lee(post("/usuarios/consulta_usuario", token, Map.of()).body());
    }

    @Test
    void modificaPerfilSoloAfectaAlDuenoDelToken() throws Exception {
        String mio = registraYLoguea("mio@correo.com");
        String ajeno = registraYLoguea("ajeno@correo.com");

        HttpResponse<String> r = post("/usuarios/modifica_usuario", mio, cambios());

        assertEquals(200, r.statusCode());
        var propio = perfil(mio);
        assertEquals("Maria", propio.get("nombre").asText());
        assertEquals("Gomez", propio.get("apellido_paterno").asText());
        assertEquals("Ruiz", propio.get("apellido_materno").asText());
        assertEquals("1999-01-31", propio.get("fecha_nacimiento").asText());
        assertEquals(5598765432L, propio.get("telefono").asLong());
        assertEquals("M", propio.get("genero").asText());
        assertEquals("mio@correo.com", propio.get("email").asText());
        var otro = perfil(ajeno);
        assertEquals("Ana", otro.get("nombre").asText());
        assertEquals("Lopez", otro.get("apellido_paterno").asText());
    }

    @Test
    void modificaPerfilSinTokenDevuelve401() throws Exception {
        assertEquals(401, post("/usuarios/modifica_usuario", null, cambios()).statusCode());
        assertEquals(401, post("/usuarios/modifica_usuario", "inventado", cambios()).statusCode());
    }

    @Test
    void modificaPerfilValidaCamposObligatoriosYFormatos() throws Exception {
        String token = registraYLoguea("valido@correo.com");
        Map<String, Object> sinNombre = cambios();
        sinNombre.remove("nombre");
        Map<String, Object> fechaMala = cambios();
        fechaMala.put("fecha_nacimiento", "31/01/1999");
        Map<String, Object> generoLargo = cambios();
        generoLargo.put("genero", "Masculino");

        HttpResponse<String> a = post("/usuarios/modifica_usuario", token, sinNombre);
        HttpResponse<String> b = post("/usuarios/modifica_usuario", token, fechaMala);
        HttpResponse<String> c = post("/usuarios/modifica_usuario", token, generoLargo);

        assertEquals(400, a.statusCode());
        assertEquals("Faltan campos obligatorios: nombre", mensaje(a));
        assertEquals(400, b.statusCode());
        assertEquals("fecha_nacimiento debe tener el formato AAAA-MM-DD", mensaje(b));
        assertEquals(400, c.statusCode());
        assertEquals("genero debe ser un solo caracter", mensaje(c));
        assertEquals("Ana", perfil(token).get("nombre").asText());
    }

    @Test
    void cambiaLaFotoSoloDelDuenoYLaReemplaza() throws Exception {
        Map<String, Object> conFoto = usuario("cambia@correo.com");
        conFoto.put("foto", Base64.getEncoder().encodeToString(new byte[] {1, 1}));
        post("/usuarios/alta_usuario", null, conFoto);
        String mio = loguea("cambia@correo.com");
        String ajeno = registraYLoguea("vecino@correo.com");
        String nueva = Base64.getEncoder().encodeToString(new byte[] {4, 5, 6});

        HttpResponse<String> r = post("/usuarios/modifica_foto", mio, Map.of("foto", nueva));

        assertEquals(200, r.statusCode());
        assertEquals(nueva, perfil(mio).get("foto").asText());
        assertTrue(perfil(ajeno).get("foto").isNull());
        try (Connection c = conexion(); Statement s = c.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM fotos_usuarios");
            rs.next();
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void agregaFotoAUsuarioQueNoTeniaYValidaBase64() throws Exception {
        String token = registraYLoguea("nueva@correo.com");

        HttpResponse<String> mala = post("/usuarios/modifica_foto", token, Map.of("foto", "no es base64!"));
        HttpResponse<String> falta = post("/usuarios/modifica_foto", token, Map.of());
        HttpResponse<String> ok = post("/usuarios/modifica_foto", token,
                Map.of("foto", Base64.getEncoder().encodeToString(new byte[] {7})));

        assertEquals(400, mala.statusCode());
        assertEquals("foto debe estar en Base64 válido", mensaje(mala));
        assertEquals(400, falta.statusCode());
        assertEquals("Faltan campos obligatorios: foto", mensaje(falta));
        assertEquals(200, ok.statusCode());
        assertEquals(Base64.getEncoder().encodeToString(new byte[] {7}), perfil(token).get("foto").asText());
    }

    @Test
    void quitaLaFotoSoloDelDueno() throws Exception {
        String foto = Base64.getEncoder().encodeToString(new byte[] {3, 3});
        Map<String, Object> a = usuario("quita@correo.com");
        a.put("foto", foto);
        Map<String, Object> b = usuario("conserva@correo.com");
        b.put("foto", foto);
        post("/usuarios/alta_usuario", null, a);
        post("/usuarios/alta_usuario", null, b);
        String mio = loguea("quita@correo.com");
        String ajeno = loguea("conserva@correo.com");

        assertEquals(200, post("/usuarios/elimina_foto", mio, Map.of()).statusCode());

        assertTrue(perfil(mio).get("foto").isNull());
        assertEquals(foto, perfil(ajeno).get("foto").asText());
    }

    @Test
    void cambiarOQuitarFotoSinTokenDevuelve401() throws Exception {
        assertEquals(401, post("/usuarios/modifica_foto", null, Map.of("foto", "AQ==")).statusCode());
        assertEquals(401, post("/usuarios/elimina_foto", "inventado", Map.of()).statusCode());
    }

    @Test
    void eliminaUsuarioVaciaElCarritoYBorraFotoYRegistro() throws Exception {
        comprasVaciaCarritoBien();
        Map<String, Object> cuerpo = usuario("baja@correo.com");
        cuerpo.put("foto", Base64.getEncoder().encodeToString(new byte[] {1, 2, 3}));
        assertEquals(200, post("/usuarios/alta_usuario", null, cuerpo).statusCode());
        post("/usuarios/alta_usuario", null, usuario("queda@correo.com"));
        String token = loguea("baja@correo.com");
        long id = Json.lee(post("/usuarios/valida_token", token, Map.of()).body()).get("id_usuario").asLong();

        HttpResponse<String> r = post("/usuarios/elimina_usuario", token, Map.of());

        assertEquals(200, r.statusCode());
        assertEquals("OK", mensaje(r));
        assertEquals(0, usuariosEnBase("baja@correo.com"));
        assertEquals(1, usuariosEnBase("queda@correo.com"));
        assertEquals(0, fotosEnBase());
        compras.verify(1, postRequestedFor(urlEqualTo("/compras/vacia_carrito_usuario"))
                .withRequestBody(WireMock.equalToJson("{\"id_usuario\":" + id + "}")));
        assertEquals(401, post("/usuarios/consulta_usuario", token, Map.of()).statusCode());
    }

    @Test
    void eliminaUsuarioConComprasRechazandoNoBorraNadaYDevuelveElError() throws Exception {
        compras.stubFor(WireMock.post(urlEqualTo("/compras/vacia_carrito_usuario"))
                .willReturn(aResponse().withStatus(400)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"mensaje\":\"No se pudo vaciar el Carrito\"}")));
        Map<String, Object> cuerpo = usuario("firme@correo.com");
        cuerpo.put("foto", Base64.getEncoder().encodeToString(new byte[] {9}));
        post("/usuarios/alta_usuario", null, cuerpo);
        String token = loguea("firme@correo.com");

        HttpResponse<String> r = post("/usuarios/elimina_usuario", token, Map.of());

        assertEquals(400, r.statusCode());
        assertEquals("No se pudo vaciar el Carrito", mensaje(r));
        assertEquals(1, usuariosEnBase("firme@correo.com"));
        assertEquals(1, fotosEnBase());
        assertEquals(200, post("/usuarios/consulta_usuario", token, Map.of()).statusCode());
    }

    @Test
    void eliminaUsuarioConComprasCaidoNoBorraNada() throws Exception {
        compras.stubFor(WireMock.post(urlEqualTo("/compras/vacia_carrito_usuario"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        post("/usuarios/alta_usuario", null, usuario("caido@correo.com"));
        String token = loguea("caido@correo.com");

        HttpResponse<String> r = post("/usuarios/elimina_usuario", token, Map.of());

        assertEquals(400, r.statusCode());
        assertEquals(1, usuariosEnBase("caido@correo.com"));
    }

    @Test
    void eliminaUsuarioSoloAplicaAlDuenioDelToken() throws Exception {
        comprasVaciaCarritoBien();
        post("/usuarios/alta_usuario", null, usuario("a@correo.com"));
        post("/usuarios/alta_usuario", null, usuario("b@correo.com"));
        String tokenA = loguea("a@correo.com");
        loguea("b@correo.com");

        // Un id_usuario en el cuerpo se ignora: solo se da de baja el dueño del token.
        HttpResponse<String> r = post("/usuarios/elimina_usuario", tokenA, Map.of("id_usuario", 999));

        assertEquals(200, r.statusCode());
        assertEquals(0, usuariosEnBase("a@correo.com"));
        assertEquals(1, usuariosEnBase("b@correo.com"));
    }

    @Test
    void eliminaUsuarioSinTokenOInvalidoDevuelve401SinLlamarACompras() throws Exception {
        comprasVaciaCarritoBien();
        post("/usuarios/alta_usuario", null, usuario("seguro@correo.com"));

        assertEquals(401, post("/usuarios/elimina_usuario", null, Map.of()).statusCode());
        assertEquals(401, post("/usuarios/elimina_usuario", "tokenInvalido", Map.of()).statusCode());

        assertEquals(1, usuariosEnBase("seguro@correo.com"));
        compras.verify(0, postRequestedFor(urlEqualTo("/compras/vacia_carrito_usuario")));
    }

    static HttpResponse<String> post(String ruta, String token, Map<String, ?> cuerpo) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + ruta))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.escribe(cuerpo)));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
