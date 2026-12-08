package com.tienda.articulos;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;

/** Pool de conexiones JDBC hacia la base del servicio. */
public final class Database implements AutoCloseable {

    private final HikariDataSource pool;

    public Database(Config config) {
        HikariConfig hikari = new HikariConfig();
        hikari.setDriverClassName("com.mysql.cj.jdbc.Driver");
        hikari.setJdbcUrl(config.jdbcUrl());
        hikari.setUsername(config.user());
        hikari.setPassword(config.password());
        hikari.setMaximumPoolSize(10);
        this.pool = new HikariDataSource(hikari);
    }

    public Connection conexion() throws SQLException {
        return pool.getConnection();
    }

    @Override
    public void close() {
        pool.close();
    }
}
