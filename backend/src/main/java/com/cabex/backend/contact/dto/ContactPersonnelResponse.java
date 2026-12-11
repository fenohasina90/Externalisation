package com.cabex.backend.contact.dto;

public record ContactPersonnelResponse(
        Integer id,
        String nom,
        String telephone,
        String email,
        Boolean actif,
        String poste
) {
}
