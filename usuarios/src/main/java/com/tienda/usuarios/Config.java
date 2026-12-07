package com.tienda.usuarios;

/** Conexión a MySQL; en producción viene de variables de entorno (Secrets de Kubernetes). */
public record Config(String host, int port, String database, String user, String password, boolean ssl) {

    public static Config fromEnv() {
        return new Config(
                requerida("DB_HOST"),
                Integer.parseInt(System.getenv().getOrDefault("DB_PORT", "3306")),
                System.getenv().getOrDefault("DB_NAME", "t92016630426bdgu"),
                requerida("DB_USER"),
                requerida("DB_PASSWORD"),
                !"false".equalsIgnoreCase(System.getenv().getOrDefault("DB_SSL", "true")));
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
