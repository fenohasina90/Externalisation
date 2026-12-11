package com.cabex.backend.document.service;

import com.cabex.backend.facture.dto.FactureValideeFicheResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Règle de contenu de la situation de facturation jointe à un e-mail de facture :
 * année en cours en totalité, impayées des années précédentes, rien si vide.
 */
class SituationFacturationTest {

    private static final LocalDate AUJOURDHUI = LocalDate.of(2026, 12, 11);

    private FactureValideeFicheResponse fiche(int id, LocalDate date, String montant,
                                              String paye, String reste) {
        return new FactureValideeFicheResponse(
                id, "FV-" + id, "PRESTATION", null, null, 10, "DEM-10", "Service",
                "PRESTATION", null, new BigDecimal(montant), new BigDecimal(paye),
                new BigDecimal(reste), date, List.of(), List.of());
    }

    private List<Integer> ids(List<FactureValideeFicheResponse> fiches) {
        return fiches.stream().map(FactureValideeFicheResponse::id).toList();
    }

    @Test
    void anneeCouranteEnTotaliteEtImpayeesDesAnneesAnterieures() {
        List<FactureValideeFicheResponse> fiches = List.of(
                fiche(1, LocalDate.of(2026, 3, 1), "1000", "0", "1000"),  // courante impayée
                fiche(2, LocalDate.of(2026, 5, 1), "1000", "1000", "0"),  // courante payée
                fiche(3, LocalDate.of(2025, 4, 1), "1000", "200", "800"), // antérieure impayée
                fiche(4, LocalDate.of(2025, 6, 1), "1000", "1000", "0"),  // antérieure payée
                fiche(5, LocalDate.of(2024, 2, 1), "1000", "0", "1000")); // ancienne impayée

        assertEquals(List.of(1, 2, 3, 5),
                ids(DocumentGestionService.filtrerSituationFacturation(fiches, AUJOURDHUI)));
    }

    @Test
    void sansFactureAnneeCouranteGardeLesImpayeesAnterieures() {
        List<FactureValideeFicheResponse> fiches = List.of(
                fiche(1, LocalDate.of(2025, 4, 1), "1000", "0", "1000"),
                fiche(2, LocalDate.of(2025, 6, 1), "1000", "1000", "0"));

        assertEquals(List.of(1),
                ids(DocumentGestionService.filtrerSituationFacturation(fiches, AUJOURDHUI)));
    }

    @Test
    void impayeeAncienneConserveeMemeSansAnneePrecedente() {
        List<FactureValideeFicheResponse> fiches = List.of(
                fiche(1, LocalDate.of(2023, 9, 1), "1000", "0", "1000"));

        assertEquals(List.of(1),
                ids(DocumentGestionService.filtrerSituationFacturation(fiches, AUJOURDHUI)));
    }

    @Test
    void rienAEnvoyerSiNiFactureCouranteNiImpayee() {
        List<FactureValideeFicheResponse> fiches = List.of(
                fiche(1, LocalDate.of(2025, 4, 1), "1000", "1000", "0"),
                fiche(2, LocalDate.of(2024, 6, 1), "1000", "1000", "0"));

        assertTrue(DocumentGestionService
                .filtrerSituationFacturation(fiches, AUJOURDHUI).isEmpty());
    }

    @Test
    void listeVideOuDateAbsenteIgnoree() {
        assertTrue(DocumentGestionService
                .filtrerSituationFacturation(List.of(), AUJOURDHUI).isEmpty());
        assertTrue(DocumentGestionService
                .filtrerSituationFacturation(null, AUJOURDHUI).isEmpty());

        List<FactureValideeFicheResponse> sansDate = List.of(
                fiche(1, null, "1000", "0", "1000"));
        assertTrue(DocumentGestionService
                .filtrerSituationFacturation(sansDate, AUJOURDHUI).isEmpty());
    }
}
