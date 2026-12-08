package com.tienda.usuarios;

import at.favre.lib.crypto.bcrypt.BCrypt;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.security.SecureRandom;
import java.sql.SQLException;

/** Operaciones RPC de Gestión de usuarios: POST con cuerpo JSON y nombres en snake_case. */
@Path("usuarios")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class UsuariosResource {

    private static final String ALFABETO = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int LONGITUD_TOKEN = 20;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UsuarioRepository repo;
    private final ComprasClient compras;

    public UsuariosResource(UsuarioRepository repo, ComprasClient compras) {
        this.repo = repo;
        this.compras = compras;
    }

    public record Login(String email, String password) {}

    public record Sesion(String token) {}

    @POST
    @Path("alta_usuario")
    public Mensaje altaUsuario(AltaUsuario cuerpo) throws SQLException {
        if (cuerpo == null) throw ApiException.solicitudInvalida("Falta el cuerpo de la solicitud");
        cuerpo.valida();
        String hash = BCrypt.withDefaults().hashToString(12, cuerpo.password().toCharArray());
        repo.registra(cuerpo, hash);
        return Mensaje.OK;
    }

    @POST
    @Path("login")
    public Sesion login(Login cuerpo) throws SQLException {
        if (cuerpo == null || cuerpo.email() == null || cuerpo.password() == null) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: email, password");
        }
        var credenciales = repo.buscaCredenciales(cuerpo.email());
        boolean valido = credenciales.isPresent()
                && BCrypt.verifyer().verify(cuerpo.password().toCharArray(), credenciales.get().passwordHash()).verified;
        if (!valido) throw ApiException.solicitudInvalida("Email o contraseña incorrectos");
        String token = generaToken();
        repo.guardaToken(credenciales.get().id(), token);
        return new Sesion(token);
    }

    @POST
    @Path("logout")
    public Mensaje logout(@HeaderParam("Authorization") String authorization) throws SQLException {
        String token = extraeToken(authorization);
        if (token == null || !repo.borraToken(token)) {
            throw ApiException.noAutorizado("Token ausente o inválido");
        }
        return Mensaje.OK;
    }

    @POST
    @Path("consulta_usuario")
    public UsuarioRepository.Perfil consultaUsuario(@HeaderParam("Authorization") String authorization)
            throws SQLException {
        return repo.consulta(autentica(authorization).idUsuario());
    }

    @POST
    @Path("modifica_usuario")
    public Mensaje modificaUsuario(@HeaderParam("Authorization") String authorization, ModificaUsuario cuerpo)
            throws SQLException {
        UsuarioRepository.UsuarioAutenticado usuario = autentica(authorization);
        if (cuerpo == null) throw ApiException.solicitudInvalida("Falta el cuerpo de la solicitud");
        cuerpo.valida();
        repo.modifica(usuario.idUsuario(), cuerpo);
        return Mensaje.OK;
    }

    @POST
    @Path("modifica_foto")
    public Mensaje modificaFoto(@HeaderParam("Authorization") String authorization, ModificaFoto cuerpo)
            throws SQLException {
        UsuarioRepository.UsuarioAutenticado usuario = autentica(authorization);
        Campos.exige("foto", cuerpo == null ? null : cuerpo.foto());
        repo.reemplazaFoto(usuario.idUsuario(), Campos.foto(cuerpo.foto()));
        return Mensaje.OK;
    }

    @POST
    @Path("elimina_foto")
    public Mensaje eliminaFoto(@HeaderParam("Authorization") String authorization) throws SQLException {
        repo.eliminaFoto(autentica(authorization).idUsuario());
        return Mensaje.OK;
    }

    /** Baja de la cuenta del dueño del token: si compras no vacía el Carrito, no se borra nada. */
    @POST
    @Path("elimina_usuario")
    public Mensaje eliminaUsuario(@HeaderParam("Authorization") String authorization) throws SQLException {
        long idUsuario = autentica(authorization).idUsuario();
        compras.vaciaCarrito(idUsuario);
        repo.elimina(idUsuario);
        return Mensaje.OK;
    }

    /** Operación interna para los demás servicios: no se expone en el gateway. */
    @POST
    @Path("valida_token")
    public ValidaToken validaToken(@HeaderParam("Authorization") String authorization) throws SQLException {
        UsuarioRepository.UsuarioAutenticado usuario = autentica(authorization);
        return new ValidaToken(usuario.idUsuario(), usuario.email());
    }

    public record ValidaToken(long idUsuario, String email) {}

    private UsuarioRepository.UsuarioAutenticado autentica(String authorization) throws SQLException {
        String token = extraeToken(authorization);
        if (token == null) throw ApiException.noAutorizado("Token ausente o inválido");
        return repo.buscaPorToken(token).orElseThrow(() -> ApiException.noAutorizado("Token ausente o inválido"));
    }

    static String extraeToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) return null;
        String token = authorization.substring("Bearer ".length()).trim();
        return token.isEmpty() ? null : token;
    }

    private static String generaToken() {
        StringBuilder sb = new StringBuilder(LONGITUD_TOKEN);
        for (int i = 0; i < LONGITUD_TOKEN; i++) sb.append(ALFABETO.charAt(RANDOM.nextInt(ALFABETO.length())));
        return sb.toString();
    }
}
