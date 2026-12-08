package com.tienda.compras;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Acceso JDBC al Carrito (tabla carrito_compra). */
public class CarritoRepository {

    /** Renglón del Carrito: un Artículo con la cantidad deseada. */
    public record Renglon(long idArticulo, int cantidad) {}

    private final Database db;

    public CarritoRepository(Database db) {
        this.db = db;
    }

    /** Suma la cantidad al renglón existente y exige que el total no pase de las Existencias; no las descuenta. */
    public void agrega(long idUsuario, long idArticulo, int cantidad) throws SQLException {
        try (Connection c = db.conexion()) {
            c.setAutoCommit(false);
            try {
                // El bloqueo sobre el renglón de Existencias serializa agregados concurrentes del mismo Artículo.
                int existencias = existencias(c, idArticulo);
                long total = (long) enCarrito(c, idUsuario, idArticulo) + cantidad;
                if (total > existencias) {
                    throw ApiException.solicitudInvalida("La cantidad solicitada excede las Existencias disponibles ("
                            + existencias + ")");
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO carrito_compra (id_usuario, id_articulo, cantidad) VALUES (?,?,?) "
                                + "ON DUPLICATE KEY UPDATE cantidad = ?")) {
                    ps.setLong(1, idUsuario);
                    ps.setLong(2, idArticulo);
                    ps.setInt(3, (int) total);
                    ps.setInt(4, (int) total);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public List<Renglon> lista(long idUsuario) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id_articulo, cantidad FROM carrito_compra WHERE id_usuario = ? ORDER BY id_articulo")) {
            ps.setLong(1, idUsuario);
            try (ResultSet rs = ps.executeQuery()) {
                List<Renglon> renglones = new ArrayList<>();
                while (rs.next()) renglones.add(new Renglon(rs.getLong(1), rs.getInt(2)));
                return renglones;
            }
        }
    }

    public void quita(long idUsuario, long idArticulo) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM carrito_compra WHERE id_usuario = ? AND id_articulo = ?")) {
            ps.setLong(1, idUsuario);
            ps.setLong(2, idArticulo);
            if (ps.executeUpdate() == 0) throw ApiException.solicitudInvalida("El artículo no está en el Carrito");
        }
    }

    public void vacia(long idUsuario) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement("DELETE FROM carrito_compra WHERE id_usuario = ?")) {
            ps.setLong(1, idUsuario);
            ps.executeUpdate();
        }
    }

    /** Todo o nada: valida las Existencias de cada renglón, las descuenta y vacía el Carrito en una transacción. */
    public void finalizaCompra(long idUsuario) throws SQLException {
        try (Connection c = db.conexion()) {
            c.setAutoCommit(false);
            try {
                List<Renglon> renglones = renglonesBloqueados(c, idUsuario);
                if (renglones.isEmpty()) throw ApiException.solicitudInvalida("El Carrito está vacío");
                // Orden por id_articulo: evita interbloqueos entre Compras concurrentes.
                for (Renglon r : renglones) {
                    int disponibles = existencias(c, r.idArticulo());
                    if (r.cantidad() > disponibles) {
                        throw ApiException.solicitudInvalida("Existencias insuficientes del artículo " + r.idArticulo()
                                + " (disponibles: " + disponibles + ")");
                    }
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE stock SET cantidad = cantidad - ? WHERE id_articulo = ?")) {
                        ps.setInt(1, r.cantidad());
                        ps.setLong(2, r.idArticulo());
                        ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM carrito_compra WHERE id_usuario = ?")) {
                    ps.setLong(1, idUsuario);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static List<Renglon> renglonesBloqueados(Connection c, long idUsuario) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id_articulo, cantidad FROM carrito_compra WHERE id_usuario = ? ORDER BY id_articulo FOR UPDATE")) {
            ps.setLong(1, idUsuario);
            try (ResultSet rs = ps.executeQuery()) {
                List<Renglon> renglones = new ArrayList<>();
                while (rs.next()) renglones.add(new Renglon(rs.getLong(1), rs.getInt(2)));
                return renglones;
            }
        }
    }

    private static int existencias(Connection c, long idArticulo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT cantidad FROM stock WHERE id_articulo = ? FOR UPDATE")) {
            ps.setLong(1, idArticulo);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw ApiException.solicitudInvalida("El artículo no tiene Existencias registradas");
                return rs.getInt(1);
            }
        }
    }

    private static int enCarrito(Connection c, long idUsuario, long idArticulo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT cantidad FROM carrito_compra WHERE id_usuario = ? AND id_articulo = ? FOR UPDATE")) {
            ps.setLong(1, idUsuario);
            ps.setLong(2, idArticulo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }
}
