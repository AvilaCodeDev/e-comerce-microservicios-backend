-- Gestión de artículos: base t92016630426bdga
-- El usuario MySQL del servicio debe tener permisos solo sobre esta base.
CREATE DATABASE IF NOT EXISTS t92016630426bdga CHARACTER SET utf8mb4;
USE t92016630426bdga;

-- Catálogo de Artículos.
CREATE TABLE IF NOT EXISTS stock (
  id_articulo BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  nombre      VARCHAR(100)  NOT NULL,
  descripcion VARCHAR(500)  NOT NULL,
  precio      DECIMAL(10,2) NOT NULL
);

-- Fotos de cada Artículo.
CREATE TABLE IF NOT EXISTS fotos_articulos (
  id_foto     BIGINT   NOT NULL AUTO_INCREMENT PRIMARY KEY,
  foto        LONGBLOB NOT NULL,
  id_articulo BIGINT   NOT NULL,
  FOREIGN KEY (id_articulo) REFERENCES stock (id_articulo)
);
