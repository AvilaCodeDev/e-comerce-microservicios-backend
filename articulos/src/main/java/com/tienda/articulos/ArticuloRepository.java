package com.tienda.articulos;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/** Acceso JDBC a los Artículos (tabla stock) y sus fotos. */
public class ArticuloRepository {

    /** Paso que corre dentro de la transacción del alta, antes del commit. */
    @FunctionalInterface
    public interface AntesDelCommit {
        void ejecuta(long idArticulo);
    }

    /** Artículo sin fotos, como aparece en listados y búsquedas. */
    public record Resumen(long idArticulo, String nombre, String descripcion, BigDecimal precio) {}

    /** Artículo con sus fotos en Base64. */
    public record Detalle(long idArticulo, String nombre, String descripcion, BigDecimal precio,
                          List<String> fotos) {}

    private static final String SELECT_RESUMEN = "SELECT id_articulo, nombre, descripcion, precio FROM stock";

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

    public Optional<Detalle> consulta(long idArticulo) throws SQLException {
        try (Connection c = db.conexion()) {
            Resumen resumen;
            try (PreparedStatement ps = c.prepareStatement(SELECT_RESUMEN + " WHERE id_articulo = ?")) {
                ps.setLong(1, idArticulo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return Optional.empty();
                    resumen = resumen(rs);
                }
            }
            List<String> fotos = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT foto FROM fotos_articulos WHERE id_articulo = ? ORDER BY id_foto")) {
                ps.setLong(1, idArticulo);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) fotos.add(Base64.getEncoder().encodeToString(rs.getBytes(1)));
                }
            }
            return Optional.of(new Detalle(resumen.idArticulo(), resumen.nombre(), resumen.descripcion(),
                    resumen.precio(), fotos));
        }
    }

    public List<Resumen> lista() throws SQLException {
        return resumenes(SELECT_RESUMEN + " ORDER BY id_articulo", null);
    }

    /** Artículos cuyo nombre o descripción contienen el texto (sin distinguir mayúsculas). */
    public List<Resumen> busca(String texto) throws SQLException {
        String patron = "%" + texto.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return resumenes(SELECT_RESUMEN
                + " WHERE nombre LIKE ? OR descripcion LIKE ? ORDER BY id_articulo", patron);
    }

    private List<Resumen> resumenes(String sql, String patron) throws SQLException {
        try (Connection c = db.conexion(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (patron != null) {
                ps.setString(1, patron);
                ps.setString(2, patron);
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<Resumen> resultado = new ArrayList<>();
                while (rs.next()) resultado.add(resumen(rs));
                return resultado;
            }
        }
    }

    private static Resumen resumen(ResultSet rs) throws SQLException {
        return new Resumen(rs.getLong("id_articulo"), rs.getString("nombre"), rs.getString("descripcion"),
                rs.getBigDecimal("precio"));
    }
}
