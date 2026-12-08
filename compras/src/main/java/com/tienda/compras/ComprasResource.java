package com.tienda.compras;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Operaciones RPC de Gestión de compras: POST con cuerpo JSON y nombres en snake_case. */
@Path("compras")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class ComprasResource {

    private final ExistenciasRepository existencias;
    private final CarritoRepository carrito;
    private final UsuariosClient usuarios;
    private final ArticulosClient articulos;

    public ComprasResource(ExistenciasRepository existencias, CarritoRepository carrito, UsuariosClient usuarios,
                           ArticulosClient articulos) {
        this.existencias = existencias;
        this.carrito = carrito;
        this.usuarios = usuarios;
        this.articulos = articulos;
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

    /** Cuerpo de las operaciones del Carrito; el Usuario sale siempre del token, nunca del cuerpo. */
    public record ItemCarrito(Long idArticulo, Integer cantidad) {}

    /** Cuerpo de la operación interna vacia_carrito_usuario. */
    public record Usuario(Long idUsuario) {}

    public record RenglonCarrito(long idArticulo, String nombre, BigDecimal precio, int cantidad) {}

    public record VistaCarrito(List<RenglonCarrito> articulos) {}

    @POST
    @Path("agrega_al_carrito")
    public Mensaje agregaAlCarrito(@HeaderParam("Authorization") String authorization, ItemCarrito cuerpo)
            throws SQLException {
        long idUsuario = autentica(authorization);
        long id = idArticulo(cuerpo == null ? null : cuerpo.idArticulo());
        if (cuerpo.cantidad() == null) throw ApiException.solicitudInvalida("Faltan campos obligatorios: cantidad");
        if (cuerpo.cantidad() <= 0) throw ApiException.solicitudInvalida("cantidad debe ser mayor a 0");
        carrito.agrega(idUsuario, id, cuerpo.cantidad());
        return Mensaje.OK;
    }

    @POST
    @Path("ver_carrito")
    public VistaCarrito verCarrito(@HeaderParam("Authorization") String authorization) throws SQLException {
        long idUsuario = autentica(authorization);
        String token = extraeToken(authorization);
        List<RenglonCarrito> renglones = new ArrayList<>();
        for (CarritoRepository.Renglon r : carrito.lista(idUsuario)) {
            ArticulosClient.Articulo articulo = articulos.consulta(token, r.idArticulo());
            renglones.add(new RenglonCarrito(r.idArticulo(), articulo.nombre(), articulo.precio(), r.cantidad()));
        }
        return new VistaCarrito(renglones);
    }

    @POST
    @Path("quita_del_carrito")
    public Mensaje quitaDelCarrito(@HeaderParam("Authorization") String authorization, ItemCarrito cuerpo)
            throws SQLException {
        long idUsuario = autentica(authorization);
        carrito.quita(idUsuario, idArticulo(cuerpo == null ? null : cuerpo.idArticulo()));
        return Mensaje.OK;
    }

    @POST
    @Path("vacia_carrito")
    public Mensaje vaciaCarrito(@HeaderParam("Authorization") String authorization) throws SQLException {
        carrito.vacia(autentica(authorization));
        return Mensaje.OK;
    }

    @POST
    @Path("finaliza_compra")
    public Mensaje finalizaCompra(@HeaderParam("Authorization") String authorization) throws SQLException {
        carrito.finalizaCompra(autentica(authorization));
        return Mensaje.OK;
    }

    /** Operación interna para el servicio de usuarios (baja de cuenta): no se expone en el gateway ni pide token. */
    @POST
    @Path("vacia_carrito_usuario")
    public Mensaje vaciaCarritoUsuario(Usuario cuerpo) throws SQLException {
        if (cuerpo == null || cuerpo.idUsuario() == null) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: id_usuario");
        }
        carrito.vacia(cuerpo.idUsuario());
        return Mensaje.OK;
    }

    private long autentica(String authorization) {
        String token = extraeToken(authorization);
        if (token == null) throw ApiException.noAutorizado("Token ausente o inválido");
        return usuarios.valida(token);
    }

    static String extraeToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) return null;
        String token = authorization.substring("Bearer ".length()).trim();
        return token.isEmpty() ? null : token;
    }

    private static long idArticulo(Existencias cuerpo) {
        return idArticulo(cuerpo == null ? null : cuerpo.idArticulo());
    }

    private static long idArticulo(Long id) {
        if (id == null) throw ApiException.solicitudInvalida("Faltan campos obligatorios: id_articulo");
        if (id <= 0) throw ApiException.solicitudInvalida("id_articulo debe ser positivo");
        return id;
    }

    private static int cantidad(Existencias cuerpo) {
        if (cuerpo == null || cuerpo.cantidad() == null) {
            throw ApiException.solicitudInvalida("Faltan campos obligatorios: cantidad");
        }
        if (cuerpo.cantidad() < 0) throw ApiException.solicitudInvalida("cantidad no puede ser negativa");
        return cuerpo.cantidad();
    }
}
