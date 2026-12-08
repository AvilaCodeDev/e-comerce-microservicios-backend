package com.tienda.articulos;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Operaciones RPC de Gestión de artículos: POST con cuerpo JSON y nombres en snake_case. */
@Path("articulos")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class ArticulosResource {

    private static final int MAX_NOMBRE = 100;
    private static final int MAX_DESCRIPCION = 500;
    private static final BigDecimal MAX_PRECIO = new BigDecimal("99999999.99");

    private final ArticuloRepository repo;
    private final UsuariosClient usuarios;
    private final ComprasClient compras;

    public ArticulosResource(ArticuloRepository repo, UsuariosClient usuarios, ComprasClient compras) {
        this.repo = repo;
        this.usuarios = usuarios;
        this.compras = compras;
    }

    /** Alta del Artículo con fotos; registra las Existencias en compras antes del commit local. */
    @POST
    @Path("alta_articulo")
    public Mensaje altaArticulo(@HeaderParam("Authorization") String authorization, AltaArticulo cuerpo)
            throws SQLException {
        autentica(authorization);
        valida(cuerpo);
        List<byte[]> fotos = decodificaFotos(cuerpo.fotos());
        repo.alta(cuerpo.nombre().trim(), cuerpo.descripcion().trim(), cuerpo.precio(), fotos,
                id -> compras.altaArticulo(id, cuerpo.cantidad()));
        return Mensaje.OK;
    }

    /** Cuerpo de consulta_articulo; id_articulo es objeto para distinguir "falta" de 0. */
    public record ConsultaArticulo(Long idArticulo) {}

    /** Cuerpo de busca_articulos. */
    public record BuscaArticulos(String texto) {}

    @POST
    @Path("consulta_articulo")
    public ArticuloRepository.Detalle consultaArticulo(@HeaderParam("Authorization") String authorization,
                                                       ConsultaArticulo cuerpo) throws SQLException {
        autentica(authorization);
        return repo.consulta(idArticulo(cuerpo == null ? null : cuerpo.idArticulo()))
                .orElseThrow(() -> ApiException.solicitudInvalida("El artículo no existe"));
    }

    /** Cuerpo de modifica_articulo; los datos del Artículo se reemplazan por completo. */
    public record ModificaArticulo(Long idArticulo, String nombre, String descripcion, BigDecimal precio) {}

    /** Cuerpo de agrega_foto; la foto va en Base64. */
    public record AgregaFoto(Long idArticulo, String foto) {}

    /** Cuerpo de quita_foto. */
    public record QuitaFoto(Long idArticulo, Long idFoto) {}

    @POST
    @Path("modifica_articulo")
    public Mensaje modificaArticulo(@HeaderParam("Authorization") String authorization, ModificaArticulo cuerpo)
            throws SQLException {
        autentica(authorization);
        List<String> faltantes = new ArrayList<>();
        if (cuerpo == null || cuerpo.idArticulo() == null) faltantes.add("id_articulo");
        if (cuerpo == null || vacio(cuerpo.nombre())) faltantes.add("nombre");
        if (cuerpo == null || vacio(cuerpo.descripcion())) faltantes.add("descripcion");
        if (cuerpo == null || cuerpo.precio() == null) faltantes.add("precio");
        if (!faltantes.isEmpty()) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: " + String.join(", ", faltantes));
        }
        validaDatos(cuerpo.nombre(), cuerpo.descripcion(), cuerpo.precio());
        repo.modifica(cuerpo.idArticulo(), cuerpo.nombre().trim(), cuerpo.descripcion().trim(), cuerpo.precio());
        return Mensaje.OK;
    }

    @POST
    @Path("agrega_foto")
    public Mensaje agregaFoto(@HeaderParam("Authorization") String authorization, AgregaFoto cuerpo)
            throws SQLException {
        autentica(authorization);
        long id = idArticulo(cuerpo == null ? null : cuerpo.idArticulo());
        repo.agregaFoto(id, decodificaFoto(cuerpo.foto()));
        return Mensaje.OK;
    }

    @POST
    @Path("quita_foto")
    public Mensaje quitaFoto(@HeaderParam("Authorization") String authorization, QuitaFoto cuerpo)
            throws SQLException {
        autentica(authorization);
        long id = idArticulo(cuerpo == null ? null : cuerpo.idArticulo());
        if (cuerpo.idFoto() == null) throw ApiException.solicitudInvalida("Faltan campos obligatorios: id_foto");
        repo.quitaFoto(id, cuerpo.idFoto());
        return Mensaje.OK;
    }

    @POST
    @Path("lista_articulos")
    public List<ArticuloRepository.Resumen> listaArticulos(@HeaderParam("Authorization") String authorization)
            throws SQLException {
        autentica(authorization);
        return repo.lista();
    }

    @POST
    @Path("busca_articulos")
    public List<ArticuloRepository.Resumen> buscaArticulos(@HeaderParam("Authorization") String authorization,
                                                           BuscaArticulos cuerpo) throws SQLException {
        autentica(authorization);
        if (cuerpo == null || vacio(cuerpo.texto())) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: texto");
        }
        return repo.busca(cuerpo.texto().trim());
    }

    private void autentica(String authorization) {
        String token = extraeToken(authorization);
        if (token == null) throw ApiException.noAutorizado("Token ausente o inválido");
        usuarios.valida(token);
    }

    static String extraeToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) return null;
        String token = authorization.substring("Bearer ".length()).trim();
        return token.isEmpty() ? null : token;
    }

    private static void valida(AltaArticulo cuerpo) {
        List<String> faltantes = new ArrayList<>();
        if (cuerpo == null || vacio(cuerpo.nombre())) faltantes.add("nombre");
        if (cuerpo == null || vacio(cuerpo.descripcion())) faltantes.add("descripcion");
        if (cuerpo == null || cuerpo.precio() == null) faltantes.add("precio");
        if (cuerpo == null || cuerpo.cantidad() == null) faltantes.add("cantidad");
        if (cuerpo == null || cuerpo.fotos() == null || cuerpo.fotos().isEmpty()) faltantes.add("fotos");
        if (!faltantes.isEmpty()) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: " + String.join(", ", faltantes));
        }
        validaDatos(cuerpo.nombre(), cuerpo.descripcion(), cuerpo.precio());
        if (cuerpo.cantidad() < 0) throw ApiException.solicitudInvalida("cantidad no puede ser negativa");
    }

    /** Reglas de nombre, descripción y precio compartidas por el alta y la modificación (ya sin nulos). */
    private static void validaDatos(String nombre, String descripcion, BigDecimal precio) {
        if (nombre.trim().length() > MAX_NOMBRE) {
            throw ApiException.solicitudInvalida("nombre no puede exceder " + MAX_NOMBRE + " caracteres");
        }
        if (descripcion.trim().length() > MAX_DESCRIPCION) {
            throw ApiException.solicitudInvalida("descripcion no puede exceder " + MAX_DESCRIPCION + " caracteres");
        }
        if (precio.signum() < 0) throw ApiException.solicitudInvalida("precio no puede ser negativo");
        if (precio.stripTrailingZeros().scale() > 2) {
            throw ApiException.solicitudInvalida("precio debe tener máximo dos decimales");
        }
        if (precio.compareTo(MAX_PRECIO) > 0) throw ApiException.solicitudInvalida("precio excede el máximo permitido");
    }

    private static byte[] decodificaFoto(String base64) {
        if (vacio(base64)) throw ApiException.solicitudInvalida("Faltan campos obligatorios: foto");
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw ApiException.solicitudInvalida("La foto debe estar en Base64 válido");
        }
    }

    private static long idArticulo(Long id) {
        if (id == null) throw ApiException.solicitudInvalida("Faltan campos obligatorios: id_articulo");
        return id;
    }

    private static List<byte[]> decodificaFotos(List<String> fotos) {
        List<byte[]> resultado = new ArrayList<>();
        for (String base64 : fotos) {
            if (vacio(base64)) throw ApiException.solicitudInvalida("Las fotos no pueden estar vacías");
            try {
                resultado.add(Base64.getDecoder().decode(base64));
            } catch (IllegalArgumentException e) {
                throw ApiException.solicitudInvalida("Las fotos deben estar en Base64 válido");
            }
        }
        return resultado;
    }

    private static boolean vacio(String valor) {
        return valor == null || valor.isBlank();
    }
}
