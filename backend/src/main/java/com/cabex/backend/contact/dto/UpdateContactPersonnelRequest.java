package com.cabex.backend.contact.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateContactPersonnelRequest(
        @NotBlank(message = "Le nom est obligatoire")
        @Size(max = 200)
        String nom,

        @Size(max = 50)
        String telephone,

        @NotBlank(message = "L'email est obligatoire")
        @Email(message = "L'email doit être valide")
        @Size(max = 150)
        String email,

        Boolean actif,

        @Size(max = 150)
        String poste
) {
}
