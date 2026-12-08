package com.tienda.articulos;

/** Conexión a MySQL y URLs de otros servicios; en producción vienen de variables de entorno. */
public record Config(String host, int port, String database, String user, String password, boolean ssl,
                     String usuariosUrl, String comprasUrl) {

    public static Config fromEnv() {
        return new Config(
                requerida("DB_HOST"),
                Integer.parseInt(System.getenv().getOrDefault("DB_PORT", "3306")),
                System.getenv().getOrDefault("DB_NAME", "t92016630426bdga"),
                requerida("DB_USER"),
                requerida("DB_PASSWORD"),
                !"false".equalsIgnoreCase(System.getenv().getOrDefault("DB_SSL", "true")),
                System.getenv().getOrDefault("USUARIOS_URL", "http://usuarios:8080"),
                System.getenv().getOrDefault("COMPRAS_URL", "http://compras:8080"));
    }

    public String jdbcUrl() {
        return "jdbc:mysql://" + host + ":" + port + "/" + database
                + "?sslMode=" + (ssl ? "REQUIRED" : "DISABLED")
                + "&allowPublicKeyRetrieval=true&connectionTimeZone=UTC";
    }

    private static String requerida(String nombre) {
        String valor = System.getenv(nombre);
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("Falta la variable de entorno " + nombre);
        }
        return valor;
    }
}
