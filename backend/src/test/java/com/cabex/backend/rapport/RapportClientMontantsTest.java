package com.cabex.backend.rapport;

import com.cabex.backend.audit.service.AuditService;
import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.client.repository.SocieteRepository;
import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.demande.repository.HistoriqueDemandeRepository;
import com.cabex.backend.demande.service.LigneServiceService;
import com.cabex.backend.facture.repository.FactureValideeRepository;
import com.cabex.backend.paiement.repository.PaiementRepository;
import com.cabex.backend.rapport.dto.RapportClientLigne;
import com.cabex.backend.rapport.dto.RapportFilter;
import com.cabex.backend.rapport.service.RapportService;
import com.cabex.backend.service.repository.ServiceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Les montants du rapport client suivent la base « facturation » de la fiche client. */
@ExtendWith(MockitoExtension.class)
class RapportClientMontantsTest {

    @Mock private DemandeServiceRepository demandeRepository;
    @Mock private HistoriqueDemandeRepository historiqueRepository;
    @Mock private PaiementRepository paiementRepository;
    @Mock private SocieteRepository societeRepository;
    @Mock private ServiceRepository serviceRepository;
    @Mock private LigneServiceService ligneService;
    @Mock private FactureValideeRepository factureValideeRepository;
    @Mock private ConfigurationService configurationService;

    private RapportService service;

    @BeforeEach
    void setUp() {
        service = new RapportService(demandeRepository, historiqueRepository, paiementRepository,
                societeRepository, serviceRepository, ligneService,
                factureValideeRepository, configurationService);
    }

    @Test
    void montantsIdentiquesALaFicheFacturationDuClient() {
        Societe societe = Societe.builder().id(3).nomSociete("Atlas Conseil").build();
        DemandeService demande = DemandeService.builder().id(17)
                .referenceDemande("DEM-2026-00017").societe(societe).actif(true).build();
        when(demandeRepository.rechercher(any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(demande)));
        when(factureValideeRepository.montantsParClientRapport(
                null, null, null, null, null, null))
                .thenReturn(List.<Object[]>of(new Object[]{3,
                        new BigDecimal("165000"), new BigDecimal("55000")}));

        List<RapportClientLigne> lignes =
                service.clients(new RapportFilter(null, null, null, null, null, null));

        assertEquals(1, lignes.size());
        RapportClientLigne ligne = lignes.get(0);
        assertEquals(3, ligne.clientId());
        assertEquals(0, new BigDecimal("165000").compareTo(ligne.montantTotal()));
        assertEquals(0, new BigDecimal("55000").compareTo(ligne.montantPaye()));
        assertEquals(0, new BigDecimal("110000").compareTo(ligne.reste()));
        verify(paiementRepository, never()).sommePayeeParDemande(anyInt());
        verify(paiementRepository, never()).sommePayeeFacturesPayables(
                any(), any(), any(), any());
    }

    @Test
    void rapportServiceInclutLeMontantDesDebours() {
        com.cabex.backend.service.entity.Service serviceCatalogue =
                com.cabex.backend.service.entity.Service.builder().id(1)
                        .nomService("Audit comptable").build();
        com.cabex.backend.demande.entity.LigneService ligne =
                com.cabex.backend.demande.entity.LigneService.builder().id(1)
                        .service(serviceCatalogue).categorie("EXTERNALISATION").build();
        DemandeService demande = DemandeService.builder().id(17)
                .referenceDemande("DEM-2026-00017")
                .lignes(java.util.Set.of(ligne))
                .build();
        ligne.setDemande(demande);
        when(demandeRepository.rechercher(any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(demande)));
        when(factureValideeRepository.sommeServiceFacturesValidees(
                null, null, null, null))
                .thenReturn(List.<Object[]>of(
                        new Object[]{1, "Audit comptable", 1L, new BigDecimal("100000")},
                        new Object[]{0, "Débours", 1L, new BigDecimal("25000")}));

        List<com.cabex.backend.rapport.dto.RapportServiceLigne> lignes =
                service.services(new RapportFilter(null, null, null, null, null, null));

        assertEquals(2, lignes.size());
        com.cabex.backend.rapport.dto.RapportServiceLigne debours = lignes.stream()
                .filter(l -> l.serviceId() == 0).findFirst().orElseThrow();
        assertEquals("Débours", debours.nomService());
        assertEquals(0, new BigDecimal("25000").compareTo(debours.revenu()));
        verify(factureValideeRepository, never()).sommeMontantFacturesParService(
                any(), any(), any(), any());
    }
}
