package com.tienda.articulos;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/** Acceso JDBC a los Artículos (tabla stock) y sus fotos. */
public class ArticuloRepository {

    /** Paso que corre dentro de la transacción del alta, antes del commit. */
    @FunctionalInterface
    public interface AntesDelCommit {
        void ejecuta(long idArticulo);
    }

    private final Database db;

    public ArticuloRepository(Database db) {
        this.db = db;
    }

    /** Inserta Artículo y fotos en una transacción; si {@code antesDelCommit} falla, hace rollback. */
    public long alta(String nombre, String descripcion, BigDecimal precio, List<byte[]> fotos,
                     AntesDelCommit antesDelCommit) throws SQLException {
        try (Connection c = db.conexion()) {
            c.setAutoCommit(false);
            try {
                long id = insertaArticulo(c, nombre, descripcion, precio);
                insertaFotos(c, id, fotos);
                antesDelCommit.ejecuta(id);
                c.commit();
                return id;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static long insertaArticulo(Connection c, String nombre, String descripcion, BigDecimal precio)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO stock (nombre, descripcion, precio) VALUES (?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, nombre);
            ps.setString(2, descripcion);
            ps.setBigDecimal(3, precio);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    private static void insertaFotos(Connection c, long idArticulo, List<byte[]> fotos) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO fotos_articulos (foto, id_articulo) VALUES (?,?)")) {
            for (byte[] foto : fotos) {
                ps.setBytes(1, foto);
                ps.setLong(2, idArticulo);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }
}
