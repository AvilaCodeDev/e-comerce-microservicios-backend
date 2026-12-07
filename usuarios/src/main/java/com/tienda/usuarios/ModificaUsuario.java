package com.tienda.usuarios;

/** Cuerpo de usuarios/modifica_usuario: reemplaza los datos editables del perfil. */
public record ModificaUsuario(
        String nombre,
        String apellidoPaterno,
        String apellidoMaterno,
        String fechaNacimiento,
        Long telefono,
        String genero) {

    public void valida() {
        Campos.exige("nombre", nombre, "apellido_paterno", apellidoPaterno, "fecha_nacimiento", fechaNacimiento);
        Campos.genero(genero);
        Campos.fecha(fechaNacimiento);
    }
}
