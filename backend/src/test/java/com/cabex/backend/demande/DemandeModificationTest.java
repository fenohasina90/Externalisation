package com.cabex.backend.demande;

import com.cabex.backend.audit.service.AuditService;
import com.cabex.backend.client.entity.ClientResponsable;
import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.client.repository.ClientResponsableRepository;
import com.cabex.backend.client.repository.SocieteRepository;
import com.cabex.backend.commercial.entity.Commercial;
import com.cabex.backend.commercial.repository.CommercialRepository;
import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.demande.dto.UpdateDemandeRequest;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.entity.HistoriqueDemande;
import com.cabex.backend.demande.entity.StatutDemande;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.demande.repository.HistoriqueDemandeRepository;
import com.cabex.backend.demande.repository.LigneServiceRepository;
import com.cabex.backend.demande.repository.StatutDemandeRepository;
import com.cabex.backend.demande.service.DemandeGestionService;
import com.cabex.backend.demande.service.LigneServiceService;
import com.cabex.backend.exception.BusinessException;
import com.cabex.backend.facture.dto.FactureResponse;
import com.cabex.backend.facture.service.FactureService;
import com.cabex.backend.notification.service.NotificationService;
import com.cabex.backend.paiement.repository.PaiementRepository;
import com.cabex.backend.service.repository.ServiceRepository;
import com.cabex.backend.utilisateur.repository.UtilisateurRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Modification d'une demande encore en attente : champs libres, responsable,
 * commercial, date, mode de facturation, et traçabilité (historique + audit).
 */
@ExtendWith(MockitoExtension.class)
class DemandeModificationTest {

    @Mock private DemandeServiceRepository demandeRepository;
    @Mock private SocieteRepository societeRepository;
    @Mock private ClientResponsableRepository responsableRepository;
    @Mock private CommercialRepository commercialRepository;
    @Mock private ServiceRepository serviceRepository;
    @Mock private HistoriqueDemandeRepository historiqueRepository;
    @Mock private StatutDemandeRepository statutRepository;
    @Mock private PaiementRepository paiementRepository;
    @Mock private UtilisateurRepository utilisateurRepository;
    @Mock private NotificationService notificationService;
    @Mock private AuditService auditService;
    @Mock private LigneServiceService ligneServiceService;
    @Mock private FactureService factureService;
    @Mock private LigneServiceRepository ligneRepository;
    @Mock private ConfigurationService configurationService;

    private DemandeGestionService service;

    @BeforeEach
    void setUp() {
        service = new DemandeGestionService(demandeRepository, societeRepository,
                responsableRepository, commercialRepository, serviceRepository,
                historiqueRepository, statutRepository, paiementRepository,
                utilisateurRepository, notificationService, auditService,
                ligneServiceService, factureService, ligneRepository, configurationService);
        lenient().when(historiqueRepository.findFirstByDemandeIdOrderByIdDesc(17))
                .thenReturn(Optional.of(HistoriqueDemande.builder()
                        .statut(StatutDemande.builder().statut("EN_ATTENTE").build()).build()));
        lenient().when(statutRepository.findByStatut(anyString()))
                .thenAnswer(inv -> Optional.of(StatutDemande.builder()
                        .statut(inv.getArgument(0)).build()));
        lenient().when(demandeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(paiementRepository.sommePayeeParDemande(17)).thenReturn(BigDecimal.ZERO);
        lenient().when(ligneServiceService.montantTotalDemande(17)).thenReturn(BigDecimal.ZERO);
        lenient().when(ligneServiceService.listerParDemande(17)).thenReturn(List.of());
    }

    private DemandeService demande() {
        return DemandeService.builder().id(17)
                .referenceDemande("DEM-2026-00017").actif(true)
                .societe(Societe.builder().id(7).build())
                .dateDemande(LocalDate.of(2026, 9, 1))
                .commentaire("Ancien commentaire")
                .build();
    }

    private FactureResponse proforma(String mode, String statut) {
        return new FactureResponse(1, "PRO-01092026-00001", null, null, 17,
                "DEM-2026-00017", mode, BigDecimal.TEN, null, statut,
                null, null, null, List.of(), List.of());
    }

    @Test
    void modificationTraceeUneSeuleFoisDansHistoriqueEtAudit() {
        when(demandeRepository.findById(17)).thenReturn(Optional.of(demande()));
        when(factureService.listerParDemande(17))
                .thenReturn(List.of(proforma("PAR_SERVICE", "PROFORMA")));
        when(responsableRepository.findById(4)).thenReturn(Optional.of(
                ClientResponsable.builder().id(4).societe(Societe.builder().id(7).build()).build()));
        when(commercialRepository.findById(3)).thenReturn(Optional.of(
                Commercial.builder().id(3).nomCommercial("Nouveau commercial").build()));

        var reponse = service.update(17, new UpdateDemandeRequest(
                4, 3, LocalDate.of(2026, 10, 5), "UNIQUE", "Nouveau commentaire"));

        assertEquals(LocalDate.of(2026, 10, 5), reponse.dateDemande());
        verify(factureService).changerModeFacturation(17, "UNIQUE");

        ArgumentCaptor<HistoriqueDemande> historique = ArgumentCaptor.forClass(HistoriqueDemande.class);
        verify(historiqueRepository, times(1)).save(historique.capture());
        String resume = historique.getValue().getCommentaire();
        assertTrue(resume.startsWith("Demande modifiée : "), resume);
        assertTrue(resume.contains("responsable client"), resume);
        assertTrue(resume.contains("commercial"), resume);
        assertTrue(resume.contains("date de demande"), resume);
        assertTrue(resume.contains("commentaire"), resume);
        assertTrue(resume.contains("mode de facturation : PAR_SERVICE → UNIQUE"), resume);

        verify(auditService, times(1)).log(eq("UPDATE"), eq("DEMANDE"), eq("DemandeService"),
                eq(17L), eq("Demande avant modification"), eq(resume));
    }

    @Test
    void modificationSansChangementNeTraceRien() {
        DemandeService demande = demande();
        demande.setDateDemande(LocalDate.of(2026, 9, 1));
        demande.setCommentaire("Ancien commentaire");
        when(demandeRepository.findById(17)).thenReturn(Optional.of(demande));
        when(factureService.listerParDemande(17))
                .thenReturn(List.of(proforma("PAR_SERVICE", "PROFORMA")));

        service.update(17, new UpdateDemandeRequest(null, null,
                LocalDate.of(2026, 9, 1), "PAR_SERVICE", "Ancien commentaire"));

        verify(historiqueRepository, never()).save(any());
        verify(auditService, never()).log(anyString(), anyString(), anyString(),
                any(), any(), any());
        verify(factureService, never()).changerModeFacturation(anyInt(), anyString());
    }

    @Test
    void modificationRefuseeDesQueProformaValidee() {
        when(demandeRepository.findById(17)).thenReturn(Optional.of(demande()));
        when(factureService.listerParDemande(17))
                .thenReturn(List.of(proforma("PAR_SERVICE", "VALIDEE")));

        BusinessException erreur = assertThrows(BusinessException.class,
                () -> service.update(17, new UpdateDemandeRequest(null, null,
                        LocalDate.of(2026, 10, 5), "UNIQUE", "Modification")));

        assertTrue(erreur.getMessage().contains("proforma est déjà validée"));
        verify(demandeRepository, never()).save(any());
        verify(historiqueRepository, never()).save(any());
        verify(auditService, never()).log(anyString(), anyString(), anyString(),
                any(), any(), any());
        verify(factureService, never()).changerModeFacturation(anyInt(), anyString());
    }

    @Test
    void modificationRefuseeHorsEnAttente() {
        when(demandeRepository.findById(17)).thenReturn(Optional.of(demande()));
        when(historiqueRepository.findFirstByDemandeIdOrderByIdDesc(17))
                .thenReturn(Optional.of(HistoriqueDemande.builder()
                        .statut(StatutDemande.builder().statut("EN_COURS").build()).build()));

        assertThrows(BusinessException.class,
                () -> service.update(17, new UpdateDemandeRequest(null, null,
                        LocalDate.of(2026, 10, 5), null, "Modification")));
        verify(factureService, never()).listerParDemande(anyInt());
    }
}
