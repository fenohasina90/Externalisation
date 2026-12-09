package com.cabex.backend.facture.dto;

import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record ValiderFactureRequest(
        String commentaire,
        /** Montant validé global (optionnel — défaut : montant proforma). */
        BigDecimal montant,
        /**
         * Montants validés par ligne (une ligne par service non débours de la facture).
         * Prend la priorité sur {@link #montant}.
         */
        @Size(max = 100, message = "Trop de lignes à valider")
        List<ValiderFactureLigneRequest> lignes,
        /** Date de validation saisie par l'utilisateur (AAAA-MM-JJ). Défaut : date du jour. */
        LocalDate dateValidation
) {
}
