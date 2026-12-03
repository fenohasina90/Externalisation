package com.cabex.backend.demande.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Situation financière d'une demande, calculée service par service à partir
 * des montants des factures validées liées à chaque ligne.
 */
public record SituationFinanciereResponse(
        BigDecimal montantFacture,
        BigDecimal montantPaye,
        BigDecimal resteAPayer,
        String situation,
        List<ServiceFinancier> services
) {
    public record ServiceFinancier(
            Integer ligneServiceId,
            String libelle,
            String statutLigne,
            BigDecimal montantFacture,
            BigDecimal montantPaye,
            BigDecimal resteAPayer,
            String situation
    ) {
    }
}
