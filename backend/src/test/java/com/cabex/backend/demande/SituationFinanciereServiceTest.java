package com.cabex.backend.demande;

import com.cabex.backend.configuration.service.ConfigurationKeys;
import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.demande.dto.SituationFinanciereResponse;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.entity.LigneService;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.demande.repository.LigneServiceRepository;
import com.cabex.backend.demande.service.SituationFinanciereService;
import com.cabex.backend.facture.entity.Facture;
import com.cabex.backend.facture.entity.FactureValidee;
import com.cabex.backend.facture.repository.FactureValideeRepository;
import com.cabex.backend.paiement.repository.PaiementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SituationFinanciereServiceTest {

    @Mock private DemandeServiceRepository demandeRepository;
    @Mock private LigneServiceRepository ligneRepository;
    @Mock private FactureValideeRepository factureValideeRepository;
    @Mock private PaiementRepository paiementRepository;
    @Mock private ConfigurationService configurationService;

    private SituationFinanciereService service;

    @BeforeEach
    void setUp() {
        service = new SituationFinanciereService(demandeRepository, ligneRepository,
                factureValideeRepository, paiementRepository, configurationService);
        when(demandeRepository.findById(17)).thenReturn(Optional.of(
                DemandeService.builder().id(17).referenceDemande("DEM-17112026EXT00017").build()));
        when(configurationService.lireEntier(
                ConfigurationKeys.JOURS_RETARD_PRESTATION_DEBOURS, 5)).thenReturn(5);
        when(configurationService.lireEntier(
                ConfigurationKeys.JOURS_RETARD_ABONNEMENT, 7)).thenReturn(7);
    }

    private LigneService ligne(Integer id, BigDecimal tarif) {
        return LigneService.builder().id(id).demande(DemandeService.builder().id(17).build())
                .categorie("EXTERNALISATION").typePrestation("PRESTATION")
                .statut("EN_COURS").tarif(tarif).build();
    }

    @Test
    void factureGlobaleUniqueGardeLeMontantEntierEtListeTousLesServices() {
        LigneService l1 = ligne(1, new BigDecimal("600000"));
        LigneService l2 = ligne(2, new BigDecimal("400000"));
        when(ligneRepository.findByDemandeId(17)).thenReturn(List.of(l1, l2));

        Facture proforma = Facture.builder().id(1).modeFacturation("UNIQUE")
                .lignes(Set.of(l1, l2)).build();
        FactureValidee fv = FactureValidee.builder().id(5).montant(new BigDecimal("1000000"))
                .factureProforma(proforma)
                .valideLe(LocalDateTime.now().minusDays(10)).build();
        when(factureValideeRepository.findByDemandeIdOrderByIdAsc(17)).thenReturn(List.of(fv));
        when(paiementRepository.sommePayeeParFactureValidee(5))
                .thenReturn(new BigDecimal("500000"));

        SituationFinanciereResponse r = service.calculer(17);

        assertEquals(0, new BigDecimal("1000000").compareTo(r.montantFacture()));
        assertEquals(0, new BigDecimal("500000").compareTo(r.montantPaye()));
        assertEquals(0, new BigDecimal("500000").compareTo(r.resteAPayer()));
        assertEquals("EN_RETARD", r.situation());
        assertEquals(1, r.services().size());
        var unique = r.services().get(0);
        assertNull(unique.ligneServiceId());
        assertTrue(unique.libelle().contains("Prestation"));
        assertEquals(0, new BigDecimal("1000000").compareTo(unique.montantFacture()));
        assertEquals(0, new BigDecimal("500000").compareTo(unique.montantPaye()));
        assertEquals(0, new BigDecimal("500000").compareTo(unique.resteAPayer()));
        assertEquals("EN_RETARD", unique.situation());
    }

    @Test
    void ligneSansFactureEstNonPlanifieeEtLaSituationGlobaleSuitLesLignesEnCours() {
        LigneService l1 = ligne(1, new BigDecimal("200000"));
        LigneService l2 = ligne(2, new BigDecimal("300000"));
        when(ligneRepository.findByDemandeId(17)).thenReturn(List.of(l1, l2));

        Facture proforma = Facture.builder().id(1).modeFacturation("PAR_SERVICE")
                .lignes(Set.of(l1)).build();
        FactureValidee fv = FactureValidee.builder().id(6).montant(new BigDecimal("200000"))
                .factureProforma(proforma).valideLe(LocalDateTime.now()).build();
        when(factureValideeRepository.findByDemandeIdOrderByIdAsc(17)).thenReturn(List.of(fv));
        when(paiementRepository.sommePayeeParFactureValidee(6)).thenReturn(BigDecimal.ZERO);

        SituationFinanciereResponse r = service.calculer(17);

        assertEquals("EN_ATTENTE", r.services().get(0).situation());
        assertEquals("NON_PLANIFIE", r.services().get(1).situation());
        assertEquals("EN_ATTENTE", r.situation());
        assertEquals(0, new BigDecimal("200000").compareTo(r.montantFacture()));
        assertEquals(0, new BigDecimal("200000").compareTo(r.resteAPayer()));
    }
}
