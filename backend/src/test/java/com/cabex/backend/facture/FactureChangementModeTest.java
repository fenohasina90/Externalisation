package com.cabex.backend.facture;

import com.cabex.backend.audit.service.AuditService;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.entity.HistoriqueDemande;
import com.cabex.backend.demande.entity.LigneService;
import com.cabex.backend.demande.entity.StatutDemande;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.demande.repository.HistoriqueDemandeRepository;
import com.cabex.backend.demande.repository.HistoriqueLigneServiceRepository;
import com.cabex.backend.demande.repository.LigneServiceRepository;
import com.cabex.backend.demande.repository.StatutDemandeRepository;
import com.cabex.backend.exception.BusinessException;
import com.cabex.backend.facture.entity.Facture;
import com.cabex.backend.facture.entity.FactureProformaLigne;
import com.cabex.backend.facture.repository.FactureRepository;
import com.cabex.backend.facture.service.FactureService;
import com.cabex.backend.notification.service.NotificationService;
import com.cabex.backend.service.entity.Service;
import com.cabex.backend.utilisateur.repository.UtilisateurRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Régénération des proformas lors du changement de mode de facturation. */
@ExtendWith(MockitoExtension.class)
class FactureChangementModeTest {

    @Mock private FactureRepository factureRepository;
    @Mock private com.cabex.backend.facture.repository.FactureValideeRepository factureValideeRepository;
    @Mock private LigneServiceRepository ligneRepository;
    @Mock private HistoriqueLigneServiceRepository historiqueLigneRepository;
    @Mock private DemandeServiceRepository demandeRepository;
    @Mock private HistoriqueDemandeRepository historiqueDemandeRepository;
    @Mock private StatutDemandeRepository statutDemandeRepository;
    @Mock private UtilisateurRepository utilisateurRepository;
    @Mock private AuditService auditService;
    @Mock private NotificationService notificationService;
    @Mock private com.cabex.backend.paiement.repository.PaiementRepository paiementRepository;
    @Mock private com.cabex.backend.facture.repository.FactureValideeLigneRepository factureValideeLigneRepository;

    private FactureService service;

    @BeforeEach
    void setUp() {
        service = new FactureService(factureRepository, factureValideeRepository, ligneRepository,
                historiqueLigneRepository, demandeRepository, historiqueDemandeRepository,
                statutDemandeRepository, utilisateurRepository, auditService,
                notificationService, paiementRepository, factureValideeLigneRepository);
        lenient().when(historiqueDemandeRepository.findFirstByDemandeIdOrderByIdDesc(any()))
                .thenReturn(Optional.of(HistoriqueDemande.builder()
                        .statut(StatutDemande.builder().statut("EN_ATTENTE").build()).build()));
        lenient().when(statutDemandeRepository.findByStatut(anyString()))
                .thenAnswer(inv -> Optional.of(StatutDemande.builder()
                        .statut(inv.getArgument(0)).build()));
        lenient().when(factureRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(ligneRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(factureRepository.countByAnneeDemande(anyInt())).thenReturn(0L);
        lenient().when(ligneRepository.findByDemandeId(anyInt())).thenReturn(List.of());
        lenient().when(demandeRepository.findById(17)).thenReturn(Optional.of(demande()));
    }

    private DemandeService demande() {
        return DemandeService.builder().id(17)
                .referenceDemande("DEM-2026-00017").actif(true)
                .dateDemande(LocalDate.of(2026, 9, 18)).build();
    }

    private LigneService ligne(Integer id, DemandeService demande, String tarif) {
        return LigneService.builder().id(id).demande(demande)
                .service(Service.builder().id(id).nomService("Service " + id).build())
                .tarif(new BigDecimal(tarif)).build();
    }

    private Facture proforma(Integer id, DemandeService demande, String mode, LigneService ligne) {
        Facture facture = Facture.builder().id(id)
                .referenceFacture("PRO-18092026-0000" + id)
                .demande(demande).modeFacturation(mode).statut("PROFORMA")
                .montant(ligne.getTarif()).build();
        ligne.setFacture(facture);
        facture.getLignes().add(ligne);
        return facture;
    }

    @Test
    void changementModeDetacheLesLignesSupprimeLesProformasEtRegenere() {
        DemandeService demande = demande();
        LigneService l1 = ligne(1, demande, "2000000");
        LigneService l2 = ligne(2, demande, "7000000");
        Facture f1 = proforma(11, demande, "PAR_SERVICE", l1);
        Facture f2 = proforma(12, demande, "PAR_SERVICE", l2);
        AtomicReference<List<Facture>> stock = new AtomicReference<>(new ArrayList<>(List.of(f1, f2)));
        when(factureRepository.findByDemandeId(17))
                .thenAnswer(inv -> new ArrayList<>(stock.get()));
        doAnswer(inv -> {
            stock.get().remove(inv.getArgument(0));
            return null;
        }).when(factureRepository).delete(any(Facture.class));
        when(ligneRepository.findByDemandeIdOrderByIdAsc(17)).thenReturn(List.of(l1, l2));
        java.util.concurrent.atomic.AtomicInteger detaches = new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(inv -> {
            LigneService ligne = inv.getArgument(0);
            if (ligne.getFacture() == null) detaches.incrementAndGet();
            return ligne;
        }).when(ligneRepository).save(any(LigneService.class));

        service.changerModeFacturation(17, "UNIQUE");

        // Les lignes ont été détachées des anciennes proformas avant leur suppression,
        // puis rattachées à la nouvelle proforma UNIQUE.
        assertEquals(2, detaches.get());
        verify(factureRepository, times(2)).delete(any(Facture.class));
        verify(factureRepository).flush();
        ArgumentCaptor<Facture> creee = ArgumentCaptor.forClass(Facture.class);
        verify(factureRepository, atLeastOnce()).save(creee.capture());
        Facture nouvelle = creee.getAllValues().get(0);
        assertEquals("UNIQUE", nouvelle.getModeFacturation());
        assertEquals("PROFORMA", nouvelle.getStatut());
        assertEquals(new BigDecimal("9000000"), nouvelle.getMontant());
        assertSame(nouvelle, l1.getFacture());
        assertSame(nouvelle, l2.getFacture());
        verify(auditService).log("UPDATE", "FACTURE", "Facture", null, "PAR_SERVICE", "UNIQUE");
    }

    @Test
    void changementModeRefuseSiProformaValidee() {
        DemandeService demande = demande();
        LigneService ligne = ligne(1, demande, "2000000");
        Facture validee = proforma(11, demande, "PAR_SERVICE", ligne);
        validee.setStatut("VALIDEE");
        when(factureRepository.findByDemandeId(17)).thenReturn(List.of(validee));

        BusinessException erreur = assertThrows(BusinessException.class,
                () -> service.changerModeFacturation(17, "UNIQUE"));

        assertTrue(erreur.getMessage().contains("déjà validée"));
        verify(factureRepository, never()).delete(any());
        verify(factureRepository, never()).flush();
        verify(factureRepository, never()).save(any());
        verifyNoInteractions(auditService);
    }

    @Test
    void changementModeSansFactureNeGenereRien() {
        when(factureRepository.findByDemandeId(17)).thenReturn(List.of());

        service.changerModeFacturation(17, "UNIQUE");

        verify(factureRepository, never()).delete(any());
        verify(factureRepository, never()).save(any());
        verifyNoInteractions(auditService);
    }

    @Test
    void retraitLigneSupprimeLaLigneFigeeQuiLaReference() {
        DemandeService demande = demande();
        LigneService ligne = ligne(1, demande, "2000000");
        Facture proforma = Facture.builder().id(11).referenceFacture("PRO-18092026-00001")
                .demande(demande).modeFacturation("UNIQUE").statut("PROFORMA")
                .montant(new BigDecimal("2000000")).build();
        ligne.setFacture(proforma);
        proforma.getLignesProforma().add(FactureProformaLigne.builder().id(99)
                .factureProforma(proforma).ligneService(ligne)
                .designation("Service 1").pu(new BigDecimal("2000000")).build());
        when(factureRepository.findByDemandeId(17)).thenReturn(List.of(proforma));

        service.detacherAvantRetraitLigne(ligne);

        assertTrue(proforma.getLignesProforma().isEmpty());
        verify(factureRepository).save(proforma);
        verify(factureRepository).flush();
        verify(factureRepository, never()).delete(any());
    }

    @Test
    void retraitLigneFigeeSurProformaValideeRefuse() {
        DemandeService demande = demande();
        LigneService ligne = ligne(1, demande, "2000000");
        Facture validee = proforma(11, demande, "PAR_SERVICE", ligne);
        validee.setStatut("VALIDEE");

        assertThrows(com.cabex.backend.exception.BusinessException.class,
                () -> service.detacherAvantRetraitLigne(ligne));
        verify(factureRepository, never()).flush();
    }

    @Test
    void changementModeInvalideRefuse() {
        assertThrows(BusinessException.class,
                () -> service.changerModeFacturation(17, "TRIMESTRIEL"));
        verifyNoInteractions(auditService);
    }
}
