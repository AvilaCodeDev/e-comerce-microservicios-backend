-- Gestión de compras: base t92016630426bdgc
-- El usuario MySQL del servicio debe tener permisos solo sobre esta base.
CREATE DATABASE IF NOT EXISTS t92016630426bdgc CHARACTER SET utf8mb4;
USE t92016630426bdgc;

-- Carrito de un Usuario: un renglón por Artículo con la cantidad deseada.
CREATE TABLE IF NOT EXISTS carrito_compra (
  id_usuario  BIGINT NOT NULL,
  id_articulo BIGINT NOT NULL,
  cantidad    INT    NOT NULL,
  PRIMARY KEY (id_usuario, id_articulo)
);

-- Existencias de cada Artículo.
CREATE TABLE IF NOT EXISTS stock (
  id_articulo BIGINT NOT NULL PRIMARY KEY,
  cantidad    INT    NOT NULL
);
