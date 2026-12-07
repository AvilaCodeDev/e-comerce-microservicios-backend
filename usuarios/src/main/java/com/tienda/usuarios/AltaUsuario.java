package com.tienda.usuarios;

/** Cuerpo de usuarios/alta_usuario. La foto va en Base64 y es opcional. */
public record AltaUsuario(
        String email,
        String password,
        String nombre,
        String apellidoPaterno,
        String apellidoMaterno,
        String fechaNacimiento,
        Long telefono,
        String genero,
        String foto) {

    /** Valida los campos obligatorios y devuelve 400 con la lista de los que faltan. */
    public void valida() {
        Campos.exige("email", email, "password", password, "nombre", nombre,
                "apellido_paterno", apellidoPaterno, "fecha_nacimiento", fechaNacimiento);
        Campos.genero(genero);
    }
}
