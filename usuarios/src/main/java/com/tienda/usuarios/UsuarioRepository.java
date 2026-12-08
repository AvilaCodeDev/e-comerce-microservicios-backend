package com.tienda.usuarios;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Optional;

/** Acceso JDBC a usuarios y fotos_usuarios. */
public class UsuarioRepository {

    private static final int DUPLICADO = 1062;

    private final Database db;

    public UsuarioRepository(Database db) {
        this.db = db;
    }

    public record Credenciales(long id, String passwordHash) {}

    public record UsuarioAutenticado(long idUsuario, String email) {}

    public record Perfil(String email, String nombre, String apellidoPaterno, String apellidoMaterno,
                         String fechaNacimiento, Long telefono, String genero, String foto) {}

    /** Inserta el usuario y su foto opcional en una sola transacción. */
    public void registra(AltaUsuario u, String passwordHash) throws SQLException {
        LocalDate nacimiento = Campos.fecha(u.fechaNacimiento());
        byte[] foto = Campos.foto(u.foto());
        try (Connection c = db.conexion()) {
            c.setAutoCommit(false);
            try {
                long id = insertaUsuario(c, u, passwordHash, nacimiento);
                if (foto != null) insertaFoto(c, id, foto);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                if (e instanceof SQLException sql && sql.getErrorCode() == DUPLICADO) {
                    throw ApiException.solicitudInvalida("El email ya está registrado");
                }
                throw e;
            }
        }
    }

    private long insertaUsuario(Connection c, AltaUsuario u, String hash, LocalDate nacimiento) throws SQLException {
        String sql = "INSERT INTO usuarios (email, password, nombre, apellido_paterno, apellido_materno,"
                + " fecha_nacimiento, telefono, genero) VALUES (?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, u.email());
            ps.setString(2, hash);
            ps.setString(3, u.nombre());
            ps.setString(4, u.apellidoPaterno());
            ps.setString(5, u.apellidoMaterno());
            ps.setDate(6, Date.valueOf(nacimiento));
            if (u.telefono() == null) ps.setNull(7, Types.BIGINT); else ps.setLong(7, u.telefono());
            ps.setString(8, u.genero());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    private void insertaFoto(Connection c, long idUsuario, byte[] foto) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO fotos_usuarios (foto, id_usuario) VALUES (?,?)")) {
            ps.setBytes(1, foto);
            ps.setLong(2, idUsuario);
            ps.executeUpdate();
        }
    }

    public Optional<Credenciales> buscaCredenciales(String email) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement("SELECT id, password FROM usuarios WHERE email = ?")) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Credenciales(rs.getLong(1), rs.getString(2))) : Optional.empty();
            }
        }
    }

    /** Guarda el token del usuario, reemplazando el anterior. */
    public void guardaToken(long idUsuario, String token) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement("UPDATE usuarios SET token = ? WHERE id = ?")) {
            ps.setString(1, token);
            ps.setLong(2, idUsuario);
            ps.executeUpdate();
        }
    }

    /** Borra el token vigente; devuelve false si ningún usuario lo tenía. */
    public boolean borraToken(String token) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement("UPDATE usuarios SET token = NULL WHERE token = ?")) {
            ps.setString(1, token);
            return ps.executeUpdate() > 0;
        }
    }

    /** Usuario dueño del token vigente, si existe. */
    public Optional<UsuarioAutenticado> buscaPorToken(String token) throws SQLException {
        try (Connection c = db.conexion();
             PreparedStatement ps = c.prepareStatement("SELECT id, email FROM usuarios WHERE token = ?")) {
            ps.setString(1, token);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new UsuarioAutenticado(rs.getLong(1), rs.getString(2))) : Optional.empty();
            }
        }
    }

    public Perfil consulta(long idUsuario) throws SQLException {
        String sql = "SELECT email, nombre, apellido_paterno, apellido_materno, fecha_nacimiento, telefono, genero,"
                + " (SELECT foto FROM fotos_usuarios f WHERE f.id_usuario = u.id ORDER BY f.id_foto DESC LIMIT 1)"
                + " FROM usuarios u WHERE u.id = ?";
        try (Connection c = db.conexion(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, idUsuario);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                long telefono = rs.getLong(6);
                Long telefonoONulo = rs.wasNull() ? null : telefono;
                byte[] foto = rs.getBytes(8);
                return new Perfil(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getDate(5).toLocalDate().toString(), telefonoONulo, rs.getString(7),
                        foto == null ? null : Base64.getEncoder().encodeToString(foto));
            }
        }
    }

    public void modifica(long idUsuario, ModificaUsuario m) throws SQLException {
        String sql = "UPDATE usuarios SET nombre = ?, apellido_paterno = ?, apellido_materno = ?,"
                + " fecha_nacimiento = ?, telefono = ?, genero = ? WHERE id = ?";
        try (Connection c = db.conexion(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, m.nombre());
            ps.setString(2, m.apellidoPaterno());
            ps.setString(3, m.apellidoMaterno());
            ps.setDate(4, Date.valueOf(Campos.fecha(m.fechaNacimiento())));
            if (m.telefono() == null) ps.setNull(5, Types.BIGINT); else ps.setLong(5, m.telefono());
            ps.setString(6, m.genero());
            ps.setLong(7, idUsuario);
            ps.executeUpdate();
        }
    }

    /** Cada usuario tiene a lo más una foto: la nueva reemplaza a la anterior. */
    public void reemplazaFoto(long idUsuario, byte[] foto) throws SQLException {
        try (Connection c = db.conexion()) {
            c.setAutoCommit(false);
            try {
                borraFotos(c, idUsuario);
                insertaFoto(c, idUsuario, foto);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public void eliminaFoto(long idUsuario) throws SQLException {
        try (Connection c = db.conexion()) {
            borraFotos(c, idUsuario);
        }
    }

    /** Borra la foto y luego el registro del usuario en una sola transacción. */
    public void elimina(long idUsuario) throws SQLException {
        try (Connection c = db.conexion()) {
            c.setAutoCommit(false);
            try {
                borraFotos(c, idUsuario);
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM usuarios WHERE id = ?")) {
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

    private void borraFotos(Connection c, long idUsuario) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM fotos_usuarios WHERE id_usuario = ?")) {
            ps.setLong(1, idUsuario);
            ps.executeUpdate();
        }
    }
}
