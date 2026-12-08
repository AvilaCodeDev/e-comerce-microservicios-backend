package com.tienda.compras;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Acceso JDBC a las Existencias (tabla stock). */
public class ExistenciasRepository {

    private static final int DUPLICADO = 1062;

    private final Database db;

    public ExistenciasRepository(Database db) {
        this.db = db;
    }

    public void alta(long idArticulo, int cantidad) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement("INSERT INTO stock (id_articulo, cantidad) VALUES (?,?)")) {
            ps.setLong(1, idArticulo);
            ps.setInt(2, cantidad);
            ps.executeUpdate();
        } catch (SQLException e) {
            if (e.getErrorCode() == DUPLICADO) {
                throw ApiException.solicitudInvalida("El artículo ya tiene Existencias registradas");
            }
            throw e;
        }
    }

    public int consulta(long idArticulo) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement("SELECT cantidad FROM stock WHERE id_articulo = ?")) {
            ps.setLong(1, idArticulo);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw ApiException.solicitudInvalida("El artículo no tiene Existencias registradas");
                }
                return rs.getInt(1);
            }
        }
    }

    public void ajusta(long idArticulo, int cantidad) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement("UPDATE stock SET cantidad = ? WHERE id_articulo = ?")) {
            ps.setInt(1, cantidad);
            ps.setLong(2, idArticulo);
            // MySQL cuenta 0 filas si el valor no cambia, así que se confirma que existe con consulta().
            if (ps.executeUpdate() == 0) consulta(idArticulo);
        }
    }
}
