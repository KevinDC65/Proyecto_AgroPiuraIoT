package com.utp.AgroPiuraIoT.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Formulario para editar el nombre del usuario en Mi perfil (C2). */
public record PerfilForm(
        @NotBlank(message = "El nombre es obligatorio")
        @Size(max = 150, message = "El nombre no puede superar 150 caracteres")
        String nombre) {
}
