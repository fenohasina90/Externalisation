package com.cabex.backend.demande.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * Modification d'une demande encore en attente. Les lignes de service sont
 * modifiées séparément via les endpoints dédiés ; le mode de facturation est
 * appliqué ici et déclenche la régénération des proformas.
 */
public record UpdateDemandeRequest(
        Integer clientResponsableId,
        Integer commercialId,
        @NotNull(message = "La date de demande est obligatoire")
        LocalDate dateDemande,
        String modeFacturation,
        String commentaire
) {
}
