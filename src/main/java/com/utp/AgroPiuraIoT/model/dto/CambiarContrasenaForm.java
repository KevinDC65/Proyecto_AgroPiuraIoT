package com.utp.AgroPiuraIoT.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Formulario de cambio de contraseña desde Mi perfil (C2).
 * Aplica la misma política de complejidad C1 que {@link RegistroRequest}:
 * 8 a 72 caracteres combinando al menos una letra y un número.
 */
public record CambiarContrasenaForm(
        @NotBlank(message = "La contraseña actual es obligatoria")
        String contrasenaActual,

        @NotBlank(message = "La nueva contraseña es obligatoria")
        @Size(min = 8, max = 72, message = "La nueva contraseña debe tener entre 8 y 72 caracteres")
        @Pattern(
                regexp = RegistroRequest.PATRON_CONTRASENA,
                message = "La nueva contraseña debe incluir al menos una letra y un número")
        String nuevaContrasena,

        @NotBlank(message = "Debes confirmar la nueva contraseña")
        String confirmacion) {

    public boolean clavesCoinciden() {
        return nuevaContrasena != null && nuevaContrasena.equals(confirmacion);
    }
}
