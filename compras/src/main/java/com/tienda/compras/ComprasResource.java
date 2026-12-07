package com.tienda.compras;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.sql.SQLException;

/** Operaciones RPC de Gestión de compras: POST con cuerpo JSON y nombres en snake_case. */
@Path("compras")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class ComprasResource {

    private final ExistenciasRepository existencias;
    private final UsuariosClient usuarios;

    public ComprasResource(ExistenciasRepository existencias, UsuariosClient usuarios) {
        this.existencias = existencias;
        this.usuarios = usuarios;
    }

    /** Cuerpo de las operaciones de Existencias; los campos son objetos para distinguir "falta" de 0. */
    public record Existencias(Long idArticulo, Integer cantidad) {}

    public record ExistenciasArticulo(long idArticulo, int cantidad) {}

    /** Operación interna para el servicio de artículos: no se expone en el gateway ni pide token. */
    @POST
    @Path("alta_articulo")
    public Mensaje altaArticulo(Existencias cuerpo) throws SQLException {
        long id = idArticulo(cuerpo);
        int cantidad = cantidad(cuerpo);
        existencias.alta(id, cantidad);
        return Mensaje.OK;
    }

    @POST
    @Path("consulta_existencias")
    public ExistenciasArticulo consultaExistencias(@HeaderParam("Authorization") String authorization,
                                                   Existencias cuerpo) throws SQLException {
        autentica(authorization);
        long id = idArticulo(cuerpo);
        return new ExistenciasArticulo(id, existencias.consulta(id));
    }

    /** Fija las Existencias al valor indicado (inventario real). */
    @POST
    @Path("ajusta_existencias")
    public Mensaje ajustaExistencias(@HeaderParam("Authorization") String authorization, Existencias cuerpo)
            throws SQLException {
        autentica(authorization);
        long id = idArticulo(cuerpo);
        int cantidad = cantidad(cuerpo);
        existencias.ajusta(id, cantidad);
        return Mensaje.OK;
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

    private static long idArticulo(Existencias cuerpo) {
        if (cuerpo == null || cuerpo.idArticulo() == null) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: id_articulo");
        }
        if (cuerpo.idArticulo() <= 0) throw ApiException.solicitudInvalida("id_articulo debe ser positivo");
        return cuerpo.idArticulo();
    }

    private static int cantidad(Existencias cuerpo) {
        if (cuerpo == null || cuerpo.cantidad() == null) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: cantidad");
        }
        if (cuerpo.cantidad() < 0) throw ApiException.solicitudInvalida("cantidad no puede ser negativa");
        return cuerpo.cantidad();
    }
}
