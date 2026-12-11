package com.cabex.backend.mail;

import com.cabex.backend.client.entity.ClientResponsable;
import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.configuration.service.ConfigurationKeys;
import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.contact.entity.ContactPersonnel;
import com.cabex.backend.contact.repository.ContactPersonnelRepository;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.document.service.DocumentGestionService;
import com.cabex.backend.exception.BusinessException;
import com.cabex.backend.facture.entity.Facture;
import com.cabex.backend.facture.entity.FactureProformaLigne;
import com.cabex.backend.facture.entity.FactureValidee;
import com.cabex.backend.facture.repository.FactureRepository;
import com.cabex.backend.facture.repository.FactureValideeRepository;
import com.cabex.backend.mail.MailService.PieceJointeEmail;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ClientMailNotifierTest {

    @Mock
    private MailService mailService;
    @Mock
    private DocumentGestionService documentService;
    @Mock
    private FactureRepository factureRepository;
    @Mock
    private FactureValideeRepository factureValideeRepository;
    @Mock
    private com.cabex.backend.demande.repository.DemandeServiceRepository demandeRepository;
    @Mock
    private com.cabex.backend.paiement.repository.PaiementRepository paiementRepository;
    @Mock
    private com.cabex.backend.client.repository.SocieteRepository societeRepository;
    @Mock
    private com.cabex.backend.client.repository.ClientResponsableRepository responsableRepository;
    @Mock
    private ContactPersonnelRepository contactPersonnelRepository;
    @Mock
    private ConfigurationService configurationService;

    @InjectMocks
    private ClientMailNotifier notifier;

    private DemandeService demande(String emailResponsable, String emailSociete) {
        Societe societe = Societe.builder().id(1).nomSociete("TechPro").email(emailSociete).build();
        ClientResponsable responsable = emailResponsable == null ? null
                : ClientResponsable.builder().id(2).nomClient("Andry").email(emailResponsable).build();
        return DemandeService.builder()
                .id(10)
                .referenceDemande("DEM-01012026EXT00001")
                .societe(societe)
                .clientResponsable(responsable)
                .build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void proformasEnvoieRecapitulatifEtRemplaceLeDeboursParSaFactureValidee() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        Facture proformaService = Facture.builder().id(101)
                .referenceFacture("PRO-01012026-00001").modeFacturation("PAR_SERVICE")
                .demande(demande).build();
        Facture proformaDebours = Facture.builder().id(102)
                .referenceFacture("PRO-01012026-00002").modeFacturation("PAR_SERVICE")
                .demande(demande)
                .lignesProforma(List.of(FactureProformaLigne.builder().categorie("DEBOURS").build()))
                .build();
        when(factureRepository.findById(101)).thenReturn(Optional.of(proformaService));
        when(factureRepository.findByDemandeId(10)).thenReturn(List.of(proformaService, proformaDebours));
        FactureValidee debours = FactureValidee.builder().id(60)
                .referenceFactureValidee("00002EXT/TNR/2026").demande(demande).build();
        when(factureValideeRepository.findByDemandeIdOrderByIdAsc(10)).thenReturn(List.of(debours));
        when(documentService.recapitulatifDemande(10)).thenReturn("recap".getBytes(StandardCharsets.UTF_8));
        when(documentService.factureProforma(101)).thenReturn("p1".getBytes(StandardCharsets.UTF_8));
        when(documentService.factureValideeDocument(60)).thenReturn("debours".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerProformas(101);

        ArgumentCaptor<List<PieceJointeEmail>> pieces = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), eq(List.of("responsable@cabex.mg")), anyString(), anyString(),
                pieces.capture());
        assertEquals(3, pieces.getValue().size());
        assertTrue(pieces.getValue().get(0).nomFichier().startsWith("recapitulatif-"));
        assertTrue(pieces.getValue().get(1).nomFichier().contains("PRO-01012026-00001"));
        assertTrue(pieces.getValue().get(2).nomFichier().contains("00002EXT-TNR-2026"));
        verify(documentService, never()).factureProforma(102);
    }

    @Test
    void sansAucuneAdresseErreurVisibleEtAucunEnvoi() {
        Facture facture = Facture.builder().id(101).referenceFacture("PRO-01012026-00001")
                .modeFacturation("UNIQUE").demande(demande(null, null)).build();
        when(factureRepository.findById(101)).thenReturn(Optional.of(facture));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> notifier.envoyerProformas(101));

        assertTrue(ex.getMessage().contains("adresse e-mail"));
        verifyNoInteractions(mailService);
    }

    @Test
    void societeSansEmailEnvoieAuResponsableCommeDestinatairePrincipal() {
        Facture facture = Facture.builder().id(101).referenceFacture("PRO-01012026-00001")
                .modeFacturation("UNIQUE").demande(demande("responsable@cabex.mg", null)).build();
        when(factureRepository.findById(101)).thenReturn(Optional.of(facture));
        when(documentService.recapitulatifDemande(10))
                .thenReturn("recap".getBytes(StandardCharsets.UTF_8));
        when(documentService.factureProforma(101))
                .thenReturn("p1".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerProformas(101);

        verify(mailService).envoyerDocumentsClient(
                eq("responsable@cabex.mg"), eq(List.<String>of()),
                anyString(), anyString(), anyList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void factureValideeEnvoieLaFactureEtLaFacturationDuClient() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        FactureValidee facture = FactureValidee.builder().id(55)
                .referenceFactureValidee("00001EXT/TNR/2026")
                .montant(new BigDecimal("1000000")).demande(demande).build();
        when(factureValideeRepository.findById(55)).thenReturn(Optional.of(facture));
        byte[] pdfFacture = "facture".getBytes(StandardCharsets.UTF_8);
        byte[] pdfFacturation = "facturation".getBytes(StandardCharsets.UTF_8);
        when(documentService.factureValideeDocument(55)).thenReturn(pdfFacture);
        when(documentService.facturationClientPourEnvoiFacture(1))
                .thenReturn(pdfFacturation);
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerFactureValidee(55);

        ArgumentCaptor<List<PieceJointeEmail>> pieces = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"),
                eq(List.of("responsable@cabex.mg")),
                contains("00001EXT/TNR/2026"),
                argThat(corps -> corps.contains("le point de votre situation de facturation")
                        && corps.matches("(?s).*1.{0,2}000.{0,2}000 Ar.*")),
                pieces.capture());
        assertEquals(2, pieces.getValue().size());
        assertEquals("facture-00001EXT-TNR-2026.pdf", pieces.getValue().get(0).nomFichier());
        assertArrayEquals(pdfFacture, pieces.getValue().get(0).contenu());
        assertEquals("facturation-client-1.pdf", pieces.getValue().get(1).nomFichier());
        assertArrayEquals(pdfFacturation, pieces.getValue().get(1).contenu());
    }

    @Test
    @SuppressWarnings("unchecked")
    void factureMensuelleEnvoieAussiLaFacturationDuClient() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        FactureValidee mensuelle = FactureValidee.builder().id(56)
                .referenceFactureValidee("00002ABO-TNR/2026")
                .mois(LocalDate.of(2026, 11, 1))
                .montant(new BigDecimal("250000"))
                .factureGenerale(FactureValidee.builder().id(55).build())
                .demande(demande).build();
        when(factureValideeRepository.findById(56)).thenReturn(Optional.of(mensuelle));
        when(documentService.factureValideeDocument(56))
                .thenReturn("mensuelle".getBytes(StandardCharsets.UTF_8));
        when(documentService.facturationClientPourEnvoiFacture(1))
                .thenReturn("facturation".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerFactureValidee(56);

        ArgumentCaptor<List<PieceJointeEmail>> pieces = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), eq(List.of("responsable@cabex.mg")),
                argThat(objet -> objet.contains("Facture abonnement")
                        && objet.contains("Novembre 2026")),
                argThat(corps -> corps.matches("(?s).*250.{0,2}000 Ar.*")), pieces.capture());
        assertEquals(2, pieces.getValue().size());
        assertTrue(pieces.getValue().get(0).nomFichier().contains("00002ABO-TNR-2026"));
        assertEquals("facturation-client-1.pdf", pieces.getValue().get(1).nomFichier());
    }

    @Test
    @SuppressWarnings("unchecked")
    void demandeSansSocieteEnvoieUniquementLaFacture() {
        DemandeService demande = DemandeService.builder().id(10)
                .referenceDemande("DEM-01012026EXT00001")
                .clientResponsable(ClientResponsable.builder().id(2).nomClient("Andry")
                        .email("responsable@cabex.mg").build())
                .build();
        FactureValidee facture = FactureValidee.builder().id(55)
                .referenceFactureValidee("00001EXT/TNR/2026").demande(demande).build();
        when(factureValideeRepository.findById(55)).thenReturn(Optional.of(facture));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerFactureValidee(55);

        ArgumentCaptor<List<PieceJointeEmail>> pieces = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("responsable@cabex.mg"), eq(List.<String>of()),
                anyString(), anyString(), pieces.capture());
        assertEquals(1, pieces.getValue().size());
        verify(documentService, never()).facturationClientPourEnvoiFacture(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void paiementEnvoieFactureEtRecuAuClient() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.recuPaiement(77))
                .thenReturn("recu".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        assertDoesNotThrow(() -> notifier.notifierPaiement(77, "PAY-2026-00001", 55, demande));

        ArgumentCaptor<List<PieceJointeEmail>> pieces = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), eq(List.of("responsable@cabex.mg")),
                contains("PAY-2026-00001"), anyString(), pieces.capture());
        assertEquals(2, pieces.getValue().size());
        assertTrue(pieces.getValue().get(1).nomFichier().startsWith("recu-"));
    }

    @Test
    void echecSmtpLorsDunPaiementNeBloquePas() {
        DemandeService demande = demande("responsable@cabex.mg", null);
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.recuPaiement(77))
                .thenReturn("recu".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(false);

        assertDoesNotThrow(() -> notifier.notifierPaiement(77, "PAY-2026-00001", 55, demande));
    }

    @Test
    void ecouteurApresCommitEnvoieLeMailSansBloquer() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        when(demandeRepository.findById(10)).thenReturn(java.util.Optional.of(demande));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.recuPaiement(77))
                .thenReturn("recu".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        assertDoesNotThrow(() -> notifier.onPaiementConfirme(
                new com.cabex.backend.mail.PaiementMailEvent(77, "PAY-2026-00001", 55, 10)));

        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), eq(List.of("responsable@cabex.mg")),
                contains("PAY-2026-00001"), anyString(), anyList());
    }

    @Test
    void emailPaiementMentionneLeMontantRecu() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        when(paiementRepository.findById(77)).thenReturn(java.util.Optional.of(
                com.cabex.backend.paiement.entity.Paiement.builder()
                        .id(77).montantPaye(new BigDecimal("1250000")).build()));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.recuPaiement(77))
                .thenReturn("recu".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.notifierPaiement(77, "PAY-2026-00001", 55, demande);

        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), eq(List.of("responsable@cabex.mg")), anyString(),
                argThat(corps -> corps.matches(".*1.{0,2}250.{0,2}000 Ar.*")), anyList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void emailFacturationClientRappelleLesFiltresAppliques() {
        com.cabex.backend.client.entity.Societe societe =
                com.cabex.backend.client.entity.Societe.builder()
                        .id(3).nomSociete("TechPro").email("societe@cabex.mg").build();
        when(societeRepository.findById(3)).thenReturn(java.util.Optional.of(societe));
        when(responsableRepository.findBySocieteIdAndActifTrue(3)).thenReturn(List.of(
                ClientResponsable.builder().id(4).nomClient("Soa").email("soa@cabex.mg").build(),
                ClientResponsable.builder().id(5).nomClient("Tiana").email("tiana@cabex.mg").build()));
        when(documentService.facturationClientPdf(
                3, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 30), "desc", "PRO-"))
                .thenReturn("pdf".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerFacturationClient(
                3, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 30), "desc", "PRO-");

        ArgumentCaptor<List<String>> copies = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), copies.capture(), anyString(),
                argThat(corps -> corps.contains("01/06/2026")
                        && corps.contains("30/06/2026") && corps.contains("PRO-")),
                anyList());
        assertEquals(List.of("soa@cabex.mg", "tiana@cabex.mg"), copies.getValue());
    }

    @Test
    void echecSmtpRemonteUneErreur() {
        DemandeService demande = demande("responsable@cabex.mg", null);
        FactureValidee facture = FactureValidee.builder().id(55)
                .referenceFactureValidee("00001EXT/TNR/2026").demande(demande).build();
        when(factureValideeRepository.findById(55)).thenReturn(Optional.of(facture));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> notifier.envoyerFactureValidee(55));

        assertTrue(ex.getMessage().contains("n'a pas pu être envoyé"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void copieAuContactPersonnelActifAjouteSonEmail() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        FactureValidee facture = FactureValidee.builder().id(55)
                .referenceFactureValidee("00001EXT/TNR/2026").demande(demande).build();
        when(factureValideeRepository.findById(55)).thenReturn(Optional.of(facture));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.facturationClientPourEnvoiFacture(1))
                .thenReturn("facturation".getBytes(StandardCharsets.UTF_8));
        when(contactPersonnelRepository.findByIdAndActifTrue(9)).thenReturn(Optional.of(
                ContactPersonnel.builder().id(9).nom("Jean").email("jean@cabex.mg").actif(true).build()));
        when(contactPersonnelRepository.findByIdAndActifTrue(10)).thenReturn(Optional.of(
                ContactPersonnel.builder().id(10).nom("Alice").email("alice@cabex.mg").actif(true).build()));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerFactureValidee(55, List.of(9, 10));

        ArgumentCaptor<List<String>> copies = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), copies.capture(), anyString(), anyString(), anyList());
        assertTrue(copies.getValue().contains("responsable@cabex.mg"));
        assertTrue(copies.getValue().contains("jean@cabex.mg"));
        assertTrue(copies.getValue().contains("alice@cabex.mg"));
    }

    @Test
    void aucunContactPersonnelSelectionneNeChangePasLesCopies() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        FactureValidee facture = FactureValidee.builder().id(55)
                .referenceFactureValidee("00001EXT/TNR/2026").demande(demande).build();
        when(factureValideeRepository.findById(55)).thenReturn(Optional.of(facture));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.facturationClientPourEnvoiFacture(1))
                .thenReturn("facturation".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerFactureValidee(55);

        verifyNoInteractions(contactPersonnelRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void paiementAutomatiqueCopieLesContactsConfigures() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        when(configurationService.lireListeEntiers(
                ConfigurationKeys.COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS))
                .thenReturn(List.of(3, 4));
        when(contactPersonnelRepository.findByIdAndActifTrue(3)).thenReturn(Optional.of(
                ContactPersonnel.builder().id(3).nom("Rina").email("rina@cabex.mg").actif(true).build()));
        when(contactPersonnelRepository.findByIdAndActifTrue(4)).thenReturn(Optional.empty());
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.recuPaiement(77))
                .thenReturn("recu".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.notifierPaiement(77, "PAY-2026-00001", 55, demande);

        ArgumentCaptor<List<String>> copies = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), copies.capture(), anyString(), anyString(), anyList());
        assertEquals(List.of("responsable@cabex.mg", "rina@cabex.mg"), copies.getValue());
    }

    @Test
    void paiementAutomatiqueSansConfigurationNAjouteAucuneCopie() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        when(configurationService.lireListeEntiers(
                ConfigurationKeys.COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS))
                .thenReturn(List.of());
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.recuPaiement(77))
                .thenReturn("recu".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.notifierPaiement(77, "PAY-2026-00001", 55, demande);

        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), eq(List.of("responsable@cabex.mg")),
                anyString(), anyString(), anyList());
        verifyNoInteractions(contactPersonnelRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void paiementManuelChoisitSesCopiesSansLireLaConfiguration() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        when(contactPersonnelRepository.findByIdAndActifTrue(9)).thenReturn(Optional.of(
                ContactPersonnel.builder().id(9).nom("Jean").email("jean@cabex.mg").actif(true).build()));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.recuPaiement(77))
                .thenReturn("recu".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerPaiement(77, "PAY-2026-00001", 55, demande, List.of(9));

        ArgumentCaptor<List<String>> copies = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), copies.capture(), anyString(), anyString(), anyList());
        assertTrue(copies.getValue().contains("jean@cabex.mg"));
        verifyNoInteractions(configurationService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void tousLesResponsablesActifsDuClientSontEnCopie() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        FactureValidee facture = FactureValidee.builder().id(55)
                .referenceFactureValidee("00001EXT/TNR/2026").demande(demande).build();
        when(factureValideeRepository.findById(55)).thenReturn(Optional.of(facture));
        when(responsableRepository.findBySocieteIdAndActifTrue(1)).thenReturn(List.of(
                ClientResponsable.builder().id(2).nomClient("Andry")
                        .email("responsable@cabex.mg").build(),
                ClientResponsable.builder().id(3).nomClient("Soa").email("soa@cabex.mg").build(),
                ClientResponsable.builder().id(4).nomClient("Sans mail").build()));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.facturationClientPourEnvoiFacture(1))
                .thenReturn("facturation".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerFactureValidee(55);

        ArgumentCaptor<List<String>> copies = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), copies.capture(), anyString(), anyString(), anyList());
        assertEquals(List.of("responsable@cabex.mg", "soa@cabex.mg"), copies.getValue());
    }

    @Test
    void societeSansEmailPremierResponsablePrincipalEtLesAutresEnCopie() {
        DemandeService demande = demande("responsable@cabex.mg", null);
        when(responsableRepository.findBySocieteIdAndActifTrue(1)).thenReturn(List.of(
                ClientResponsable.builder().id(3).nomClient("Soa").email("soa@cabex.mg").build(),
                ClientResponsable.builder().id(4).nomClient("Tiana").email("tiana@cabex.mg").build()));
        FactureValidee facture = FactureValidee.builder().id(55)
                .referenceFactureValidee("00001EXT/TNR/2026").demande(demande).build();
        when(factureValideeRepository.findById(55)).thenReturn(Optional.of(facture));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.facturationClientPourEnvoiFacture(1))
                .thenReturn("facturation".getBytes(StandardCharsets.UTF_8));
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerFactureValidee(55);

        verify(mailService).envoyerDocumentsClient(
                eq("responsable@cabex.mg"),
                eq(List.of("soa@cabex.mg", "tiana@cabex.mg")),
                anyString(), anyString(), anyList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void situationVideNEstPasJointeNiAnnoncee() {
        DemandeService demande = demande("responsable@cabex.mg", "societe@cabex.mg");
        FactureValidee facture = FactureValidee.builder().id(55)
                .referenceFactureValidee("00001EXT/TNR/2026")
                .montant(new BigDecimal("1000000")).demande(demande).build();
        when(factureValideeRepository.findById(55)).thenReturn(Optional.of(facture));
        when(documentService.factureValideeDocument(55))
                .thenReturn("facture".getBytes(StandardCharsets.UTF_8));
        when(documentService.facturationClientPourEnvoiFacture(1)).thenReturn(null);
        when(mailService.envoyerDocumentsClient(
                anyString(), anyList(), anyString(), anyString(), anyList()))
                .thenReturn(true);

        notifier.envoyerFactureValidee(55);

        ArgumentCaptor<List<PieceJointeEmail>> pieces = ArgumentCaptor.forClass(List.class);
        verify(mailService).envoyerDocumentsClient(
                eq("societe@cabex.mg"), eq(List.of("responsable@cabex.mg")),
                anyString(),
                argThat(corps -> !corps.contains("situation de facturation")),
                pieces.capture());
        assertEquals(1, pieces.getValue().size());
    }
}
