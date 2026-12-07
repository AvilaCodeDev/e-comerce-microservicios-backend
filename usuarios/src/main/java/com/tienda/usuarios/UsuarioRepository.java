package com.tienda.usuarios;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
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

    /** Inserta el usuario y su foto opcional en una sola transacción. */
    public void registra(AltaUsuario u, String passwordHash) throws SQLException {
        LocalDate nacimiento;
        try {
            nacimiento = LocalDate.parse(u.fechaNacimiento());
        } catch (DateTimeParseException e) {
            throw ApiException.solicitudInvalida("fecha_nacimiento debe tener el formato AAAA-MM-DD");
        }
        byte[] foto = null;
        if (u.foto() != null && !u.foto().isBlank()) {
            try {
                foto = Base64.getDecoder().decode(u.foto());
            } catch (IllegalArgumentException e) {
                throw ApiException.solicitudInvalida("foto debe estar en Base64 válido");
            }
        }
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
}
