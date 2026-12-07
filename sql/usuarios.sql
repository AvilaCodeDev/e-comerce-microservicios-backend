-- Gestión de usuarios: base t92016630426bdgu
-- El usuario MySQL del servicio debe tener permisos solo sobre esta base.
CREATE DATABASE IF NOT EXISTS t92016630426bdgu CHARACTER SET utf8mb4;
USE t92016630426bdgu;

CREATE TABLE IF NOT EXISTS usuarios (
  id               BIGINT AUTO_INCREMENT PRIMARY KEY,
  email            VARCHAR(255) NOT NULL,
  password         VARCHAR(64)  NOT NULL,
  token            VARCHAR(20)  NULL,
  nombre           VARCHAR(100) NOT NULL,
  apellido_paterno VARCHAR(100) NOT NULL,
  apellido_materno VARCHAR(100) NULL,
  fecha_nacimiento DATE         NOT NULL,
  telefono         BIGINT       NULL,
  genero           CHAR(1)      NULL,
  CONSTRAINT uq_usuarios_email UNIQUE (email),
  CONSTRAINT uq_usuarios_token UNIQUE (token)
);

CREATE TABLE IF NOT EXISTS fotos_usuarios (
  id_foto    BIGINT AUTO_INCREMENT PRIMARY KEY,
  foto       LONGBLOB NOT NULL,
  id_usuario BIGINT   NOT NULL,
  CONSTRAINT fk_fotos_usuarios_usuario FOREIGN KEY (id_usuario) REFERENCES usuarios (id)
);
