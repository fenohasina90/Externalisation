package com.cabex.backend.facture.service;

import com.cabex.backend.audit.action.AuditActions;
import com.cabex.backend.audit.service.AuditService;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.entity.HistoriqueDemande;
import com.cabex.backend.demande.entity.HistoriqueLigneService;
import com.cabex.backend.demande.entity.LigneService;
import com.cabex.backend.demande.entity.StatutDemande;
import com.cabex.backend.demande.mapper.DemandeMapper;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.demande.repository.HistoriqueDemandeRepository;
import com.cabex.backend.demande.repository.HistoriqueLigneServiceRepository;
import com.cabex.backend.demande.repository.LigneServiceRepository;
import com.cabex.backend.demande.repository.StatutDemandeRepository;
import com.cabex.backend.demande.service.LigneServiceService;
import com.cabex.backend.exception.BusinessException;
import com.cabex.backend.exception.ErrorMessages;
import com.cabex.backend.exception.ResourceNotFoundException;
import com.cabex.backend.facture.dto.FactureLigneResponse;
import com.cabex.backend.facture.dto.FactureResponse;
import com.cabex.backend.facture.dto.FactureValideeLigneResponse;
import com.cabex.backend.facture.dto.FactureValideeFicheResponse;
import com.cabex.backend.facture.dto.ObjetLigne;
import com.cabex.backend.facture.dto.ObjetFactureValideeResponse;
import com.cabex.backend.paiement.entity.Paiement;
import java.util.Map;
import java.util.stream.Collectors;
import com.cabex.backend.facture.dto.FactureValideeResponse;
import com.cabex.backend.facture.dto.InclusionDisponibleResponse;
import com.cabex.backend.facture.entity.Facture;
import com.cabex.backend.facture.entity.FactureValidee;
import com.cabex.backend.facture.repository.FactureRepository;
import com.cabex.backend.facture.repository.FactureValideeRepository;
import com.cabex.backend.notification.service.NotificationService;
import com.cabex.backend.security.SecurityUtils;
import com.cabex.backend.utilisateur.entity.Utilisateur;
import com.cabex.backend.utilisateur.repository.UtilisateurRepository;
import com.cabex.backend.security.SecurityUtils;
import com.cabex.backend.notification.service.NotificationService;
import com.cabex.backend.utilisateur.entity.Utilisateur;
import com.cabex.backend.utilisateur.repository.UtilisateurRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/**
 * Facturation des demandes : génération des proformas (UNIQUE ou PAR_SERVICE),
 * actualisation tant que la demande est EN_ATTENTE, validation traçée.
 */
@Service
public class FactureService {

    public static final String MODE_UNIQUE = "UNIQUE";
    public static final String MODE_PAR_SERVICE = "PAR_SERVICE";

    public static final String FACTURE_PROFORMA = "PROFORMA";
    public static final String FACTURE_VALIDEE = "VALIDEE";
    public static final String FACTURE_ANNULEE = "ANNULEE";

    private static final String DEMANDE_EN_ATTENTE = "EN_ATTENTE";

    private final FactureRepository factureRepository;
    private final com.cabex.backend.facture.repository.FactureValideeRepository factureValideeRepository;
    private final LigneServiceRepository ligneRepository;
    private final HistoriqueLigneServiceRepository historiqueLigneRepository;
    private final DemandeServiceRepository demandeRepository;
    private final HistoriqueDemandeRepository historiqueDemandeRepository;
    private final StatutDemandeRepository statutDemandeRepository;
    private final UtilisateurRepository utilisateurRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final com.cabex.backend.paiement.repository.PaiementRepository paiementRepository;
    private final com.cabex.backend.facture.repository.FactureValideeLigneRepository factureValideeLigneRepository;

    public FactureService(FactureRepository factureRepository,
                          com.cabex.backend.facture.repository.FactureValideeRepository factureValideeRepository,
                          LigneServiceRepository ligneRepository,
                          HistoriqueLigneServiceRepository historiqueLigneRepository,
                          DemandeServiceRepository demandeRepository,
                          HistoriqueDemandeRepository historiqueDemandeRepository,
                          StatutDemandeRepository statutDemandeRepository,
                          UtilisateurRepository utilisateurRepository,
                          AuditService auditService,
                          NotificationService notificationService,
                          com.cabex.backend.paiement.repository.PaiementRepository paiementRepository,
                          com.cabex.backend.facture.repository.FactureValideeLigneRepository factureValideeLigneRepository) {
        this.factureRepository = factureRepository;
        this.factureValideeRepository = factureValideeRepository;
        this.ligneRepository = ligneRepository;
        this.historiqueLigneRepository = historiqueLigneRepository;
        this.demandeRepository = demandeRepository;
        this.historiqueDemandeRepository = historiqueDemandeRepository;
        this.statutDemandeRepository = statutDemandeRepository;
        this.utilisateurRepository = utilisateurRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.paiementRepository = paiementRepository;
        this.factureValideeLigneRepository = factureValideeLigneRepository;
    }

    @Transactional(readOnly = true)
    public List<FactureResponse> listerParDemande(Integer demandeId) {
        verifierDemande(demandeId);
        return factureRepository.findByDemandeId(demandeId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public FactureResponse getById(Integer id) {
        return toResponse(getFacture(id));
    }

    /** Facture validée par identifiant (pour exposition REST, sans ouverture de l'aperçu PDF). */
    @Transactional(readOnly = true)
    public FactureValideeResponse getFactureValideeById(Integer id) {
        com.cabex.backend.facture.entity.FactureValidee fv = factureValideeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Facture validée", id)));
        return toFactureValideeResponse(fv);
    }

    /** Toutes les factures de la demande existent et sont validées. */
    @Transactional(readOnly = true)
    public boolean toutesValidees(Integer demandeId) {
        List<Facture> factures = factureRepository.findByDemandeId(demandeId);
        if (factures.isEmpty()) {
            return false;
        }
        return factures.stream().allMatch(f -> FACTURE_VALIDEE.equals(f.getStatut()));
    }

    @Transactional
    public List<FactureResponse> genererPourDemande(Integer demandeId, String mode) {
        DemandeService demande = verifierDemande(demandeId);
        exigerEnAttente(demande);
        String modeNormalise = normaliserMode(mode);
        if (!factureRepository.findByDemandeId(demandeId).isEmpty()) {
            throw new BusinessException(
                    "Des factures existent déjà : modifiez les lignes de service pour les actualiser");
        }
        // EXTERNALISATION : toujours dans la proforma.
        // DEBOURS : seulement si le montant est annoncé à la création (montant figé),
        // il figure alors dans la proforma et dans la facture générale validée.
        List<LigneService> lignes = lignesDansProforma(demandeId);
        if (lignes.isEmpty()) {
            return List.of();
        }

        List<Facture> crees = new ArrayList<>();
        if (MODE_UNIQUE.equals(modeNormalise)) {
            Facture facture = creerFacture(demande, modeNormalise, BigDecimal.ZERO);
            BigDecimal total = BigDecimal.ZERO;
            for (LigneService ligne : lignes) {
                ligne.setFacture(facture);
                ligne.setTarifProforma(montantLigne(ligne));
                ligneRepository.save(ligne);
                total = total.add(montantLigne(ligne));
                ajouterHistoriqueLigne(ligne, LigneServiceService.LIGNE_CREE,
                        "Facture proforma unique générée : " + facture.getReferenceFacture());
            }
            facture.setMontant(total);
            crees.add(factureRepository.save(facture));
        } else {
            for (LigneService ligne : lignes) {
                Facture facture = creerFacture(demande, modeNormalise, montantLigne(ligne));
                facture = factureRepository.save(facture);
                ligne.setFacture(facture);
                ligne.setTarifProforma(montantLigne(ligne));
                ligneRepository.save(ligne);
                ajouterHistoriqueLigne(ligne, LigneServiceService.LIGNE_CREE,
                        "Facture proforma générée : " + facture.getReferenceFacture());
                crees.add(facture);
            }
        }

        for (Facture facture : crees) {
            synchroniserLignesProforma(facture);
        }

        ajouterHistoriqueDemande(demande, DEMANDE_EN_ATTENTE,
                "Factures proforma générées (mode " + modeNormalise + ") : " + crees.size());
        auditService.log(AuditActions.CREATE, "FACTURE", "Facture",
                null, null, demande.getReferenceDemande() + " : " + modeNormalise);

        return crees.stream().map(this::toResponse).toList();
    }

    /**
     * Synchronise les lignes persistées de la proforma avec le contenu actuel :
     * purge puis réinsère la liste (mêmes lignes reprises, même ordre).
     */
    private void synchroniserLignesProforma(Facture facture) {
        Integer factureId = facture.getId();
        List<LigneService> lignes = ligneRepository.findByDemandeIdOrderByIdAsc(facture.getDemande().getId())
                .stream()
                .filter(l -> l.getFacture() != null
                        && (factureId == null
                                ? l.getFacture() == facture
                                : factureId.equals(l.getFacture().getId())))
                .toList();
        facture.getLignesProforma().clear();
        int ordre = 1;
        for (LigneService ligne : lignes) {
            BigDecimal pu = montantLigne(ligne);
            com.cabex.backend.facture.entity.FactureProformaLigne fpl =
                    com.cabex.backend.facture.entity.FactureProformaLigne.builder()
                            .factureProforma(facture)
                            .ligneService(ligne)
                            .categorie(ligne.getCategorie() != null
                                    ? ligne.getCategorie() : com.cabex.backend.demande.service.LigneServiceService.CATEGORIE_EXTERNALISATION)
                            .typePrestation(ligne.getTypePrestation())
                            .ordre(ordre++)
                            .designation(designationLigne(ligne))
                            .pu(pu)
                            .quantite(BigDecimal.ONE)
                            .montantHtva(pu)
                            .remise(BigDecimal.ZERO)
                            .netCommercial(pu)
                            .build();
            facture.getLignesProforma().add(fpl);
        }
        factureRepository.save(facture);
    }

    /** Désignation figée affichée pour une ligne (nom du service ou désignation du débours). */
    private static String designationLigne(LigneService ligne) {
        if (com.cabex.backend.demande.service.LigneServiceService.estDebours(ligne)) {
            String d = ligne.getDesignationDebours();
            return d != null && !d.isBlank() ? d.trim() : "Débours";
        }
        String nomService = ligne.getService() != null ? ligne.getService().getNomService() : null;
        return (nomService != null && !nomService.isBlank())
                ? nomService.trim()
                : com.cabex.backend.demande.mapper.DemandeMapper.libelleLigne(ligne);
    }

    /** Désignation d'une ligne dans la facture mensuelle (préfixe « Abonnement mensuel » pour l'abonnement). */
    private static String designationLigneMensuelle(LigneService ligne) {
        if (com.cabex.backend.demande.service.LigneServiceService.ABONNEMENT_MENSUEL
                .equalsIgnoreCase(ligne.getTypePrestation())) {
            String nomService = ligne.getService() != null ? ligne.getService().getNomService() : null;
            return "Abonnement mensuel" + (nomService != null && !nomService.isBlank()
                    ? " — " + nomService.trim() : "");
        }
        return designationLigne(ligne);
    }

    /**
     * Change le mode de facturation d'une demande encore modifiable : les
     * proformas EN_ATTENTE existantes sont supprimées puis régénérées selon le
     * nouveau mode. Une proforma déjà validée bloque l'opération.
     */
    @Transactional
    public void changerModeFacturation(Integer demandeId, String mode) {
        String nouveauMode = normaliserMode(mode);
        DemandeService demande = verifierDemande(demandeId);
        exigerEnAttente(demande);
        List<Facture> factures = factureRepository.findByDemandeId(demandeId);
        if (factures.isEmpty()) {
            return;
        }
        for (Facture facture : factures) {
            if (!FACTURE_PROFORMA.equals(facture.getStatut())) {
                throw new BusinessException("La facture " + facture.getReferenceFacture()
                        + " est déjà validée : changement de mode impossible");
            }
        }
        String modeActuel = factures.get(0).getModeFacturation();
        if (nouveauMode.equalsIgnoreCase(modeActuel)) {
            return;
        }
        for (Facture facture : factures) {
            if (facture.getLignes() != null) {
                for (LigneService ligne : facture.getLignes()) {
                    ligne.setFacture(null);
                    ligneRepository.save(ligne);
                }
            }
            factureRepository.delete(facture);
        }
        factureRepository.flush();
        genererPourDemande(demandeId, nouveauMode);
        auditService.log(AuditActions.UPDATE, "FACTURE", "Facture", null, modeActuel, nouveauMode);
    }

    /**
     * Actualise les montants après ajout/modification/retrait d'une ligne.
     * Bloqué dès que la demande a quitté EN_ATTENTE ou qu'une facture est validée.
     */
    @Transactional
    public void actualiserPourDemande(Integer demandeId) {
        DemandeService demande = verifierDemande(demandeId);
        exigerEnAttente(demande);
        List<Facture> factures = factureRepository.findByDemandeId(demandeId);
        if (factures.isEmpty()) {
            return;
        }
        for (Facture facture : factures) {
            if (!FACTURE_PROFORMA.equals(facture.getStatut())) {
                throw new BusinessException(
                        "La facture " + facture.getReferenceFacture() + " est déjà validée : modification impossible");
            }
        }
        List<LigneService> lignes = lignesDansProforma(demandeId);
        if (factures.size() == 1 && MODE_UNIQUE.equals(factures.get(0).getModeFacturation())) {
            Facture unique = factures.get(0);
            BigDecimal total = BigDecimal.ZERO;
            for (LigneService ligne : lignes) {
                if (ligne.getFacture() == null) {
                    ligne.setFacture(unique);
                    ligne.setTarifProforma(montantLigne(ligne));
                    ligneRepository.save(ligne);
                }
                total = total.add(montantLigne(ligne));
            }
            unique.setMontant(total);
            factureRepository.save(unique);
            synchroniserLignesProforma(unique);
            return;
        }
        for (LigneService ligne : lignes) {
            if (ligne.getFacture() == null) {
                Facture facture = creerFacture(demande, MODE_PAR_SERVICE, montantLigne(ligne));
                facture = factureRepository.save(facture);
                ligne.setFacture(facture);
                ligne.setTarifProforma(montantLigne(ligne));
                ligneRepository.save(ligne);
            } else {
                Facture facture = ligne.getFacture();
                facture.setMontant(montantLigne(ligne));
                factureRepository.save(facture);
            }
        }
        // Supprime les proformas orphelines (ligne retirée).
        List<Facture> toutesFactures = factureRepository.findByDemandeId(demandeId);
        for (Facture facture : toutesFactures) {
            boolean rattachee = lignes.stream().anyMatch(
                    l -> l.getFacture() != null && l.getFacture().getId().equals(facture.getId()));
            if (!rattachee && MODE_PAR_SERVICE.equals(facture.getModeFacturation())) {
                factureRepository.delete(facture);
            }
        }
        for (Facture facture : factureRepository.findByDemandeId(demandeId)) {
            synchroniserLignesProforma(facture);
        }
    }

    /** Supprime la proforma individuelle d'une ligne avant son retrait. */
    @Transactional
    public void detacherAvantRetraitLigne(LigneService ligne) {
        Facture facture = ligne.getFacture();
        if (facture != null && !FACTURE_PROFORMA.equals(facture.getStatut())) {
            throw new BusinessException(
                    "La facture " + facture.getReferenceFacture() + " est déjà validée : retrait impossible");
        }
        // Les lignes figées de la proforma portent une FK vers ligne_service :
        // elles doivent disparaître avant la suppression de la ligne.
        nettoyerLignesProforma(ligne);
        if (facture != null && MODE_PAR_SERVICE.equals(facture.getModeFacturation())) {
            ligne.setFacture(null);
            factureRepository.delete(facture);
        }
    }

    /** Supprime les lignes figées qui référencent la ligne de service retirée. */
    private void nettoyerLignesProforma(LigneService ligne) {
        Integer demandeId = ligne.getDemande() != null ? ligne.getDemande().getId() : null;
        if (demandeId == null || ligne.getId() == null) {
            return;
        }
        for (Facture facture : factureRepository.findByDemandeId(demandeId)) {
            if (facture.getLignesProforma() == null) {
                continue;
            }
            boolean retire = facture.getLignesProforma().removeIf(ligneFigee ->
                    ligne.getId().equals(ligneFigee.getLigneService() != null
                            ? ligneFigee.getLigneService().getId() : null));
            if (retire) {
                factureRepository.save(facture);
            }
        }
        factureRepository.flush();
    }

    // ------------------------------------------------------------------
    // Factures validées (proforma validée, facture du mois d'abonnement,
    // facture débours)
    // ------------------------------------------------------------------

    /**
     * Toutes les factures validées de la demande, avec le suivi des paiements
     * (payé / reste à payer). Utilisée notamment par l'écran d'encaissement.
     */
    @Transactional(readOnly = true)
    public List<FactureValideeResponse> listerFacturesValidees(Integer demandeId) {
        verifierDemande(demandeId);
        return factureValideeRepository.findByDemandeIdOrderByIdAsc(demandeId).stream()
                .map(this::toFactureValideeResponse)
                .toList();
    }

    /**
     * Crée la facture du mois d'un abonnement (ou des abonnements d'une demande UNIQUE).
     *
     * <ul>
     *   <li>1ʳᵉ facture du mois d'une facture validée : renvoie la facture validée elle-même,
     *       seulement marquée du mois choisi (mois = AAAA-MM). Les lignes de la proforma
     *       deviennent les lignes PRINCIPALE de la facture (prestation + abonnement + débours) ;
     *       montant = montant de la facture validée (validé pour la demande entière).</li>
     *   <li>Factures suivantes : nouvelle facture validée « du mois », montant = somme des
     *       tarifs validés des abonnements encore actifs ; lignes PRINCIPALE = ces abonnements,
     *       lignes RAPPEL = éléments impayés repris (option). La première mensuelle fait
     *       référence de facture générale.</li>
     *</ul>
     *<p>Les factures rappels ne comptent jamais dans le montant de la facture.</p>
     */
    @Transactional
    public FactureValideeResponse creerFactureMensuelleAbonnement(Integer demandeId,
                                                                  Integer ligneServiceId,
                                                                  LocalDate dateEmission,
                                                                  String mois,
                                                                  String commentaire,
                                                                  List<Integer> inclusionLigneIds) {
        DemandeService demande = verifierDemande(demandeId);
        String statutDemande = statutActuelDemande(demandeId);
        if ("TERMINEE".equals(statutDemande) || "ANNULEE".equals(statutDemande)) {
            throw new BusinessException(
                    "La demande est " + statutDemande + " : création de facture impossible");
        }
        if (dateEmission == null) {
            throw new BusinessException("La date d'émission de la facture est obligatoire");
        }
        java.time.YearMonth moisAnnee;
        try {
            moisAnnee = java.time.YearMonth.parse(mois);
        } catch (java.time.format.DateTimeParseException e) {
            throw new BusinessException(
                    "Le mois facturé est obligatoire et doit être au format AAAA-MM (ex. 2026-01)");
        }
        java.time.LocalDate moisDebut = moisAnnee.atDay(1);
        String moisLabel = moisAnnee.getMonth().getDisplayName(java.time.format.TextStyle.FULL,
                java.util.Locale.FRANCE);
        moisLabel = Character.toUpperCase(moisLabel.charAt(0)) + moisLabel.substring(1) + " " + moisAnnee.getYear();

        LigneService ligne = ligneRepository.findById(ligneServiceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Ligne de service", ligneServiceId)));
        if (ligne.getDemande() == null || !ligne.getDemande().getId().equals(demandeId)) {
            throw new BusinessException("La ligne de service n'appartient pas à cette demande");
        }
        if (!LigneServiceService.CATEGORIE_EXTERNALISATION.equalsIgnoreCase(ligne.getCategorie())
                || !LigneServiceService.ABONNEMENT_MENSUEL.equalsIgnoreCase(ligne.getTypePrestation())) {
            throw new BusinessException(
                    "Cette action est réservée aux lignes « Abonnement mensuel »");
        }
        if (!LigneServiceService.LIGNE_EN_COURS.equals(ligne.getStatut())
                && !LigneServiceService.LIGNE_PARTIEL.equals(ligne.getStatut())) {
            throw new BusinessException(
                    "La facture du mois n'est disponible que pour un abonnement EN_COURS");
        }
        Facture proforma = ligne.getFacture();
        if (proforma == null || !FACTURE_VALIDEE.equals(proforma.getStatut())) {
            throw new BusinessException(
                    "La facture proforma doit être validée avant de créer la facture du mois");
        }
        FactureValidee generale = factureValideeRepository.findByFactureProformaId(proforma.getId())
                .orElseThrow(() -> new BusinessException(
                        "La facture validée associée à la proforma est introuvable"));
        String mode = proforma.getModeFacturation() != null
                ? proforma.getModeFacturation()
                : MODE_PAR_SERVICE;

        // Déduplication : un document par mois et par demande (UNIQUE) ou par ligne (PAR_SERVICE).
        java.util.List<com.cabex.backend.facture.entity.FactureValidee> mensuels =
                factureValideeRepository.findByDemandeIdAndMoisIsNotNull(demandeId);
        if (MODE_UNIQUE.equals(mode)) {
            boolean dejaMensuel = mensuels.stream().anyMatch(f ->
                    f.getMois() != null && f.getMois().equals(moisDebut));
            if (dejaMensuel) {
                throw new BusinessException(
                        "Une facture du mois de " + moisLabel + " existe déjà pour cette demande");
            }
        } else {
            boolean existe = mensuels.stream().anyMatch(f ->
                    f.getLigneService() != null
                            && f.getLigneService().getId().equals(ligne.getId())
                            && f.getMois() != null
                            && f.getMois().equals(moisDebut));
            if (existe) {
                throw new BusinessException(
                        "Une facture du mois de " + moisLabel + " existe déjà pour cet abonnement");
            }
        }

        if (generale.getMois() == null) {
            // ── 1ʳᵉ facture du mois : elle EST la facture validée, marquée du mois choisi. ──
            return creerPremiereFactureMensuelle(generale, proforma, demande, moisAnnee, moisDebut,
                    moisLabel, dateEmission, commentaire, inclusionLigneIds, ligne, mensuels);
        }
        // ── Factures du mois suivantes : nouvelles factures, montant abonnements actifs. ──
        return creerFactureMensuelleSuivante(generale, proforma, demande, moisAnnee, moisDebut,
                moisLabel, dateEmission, commentaire, inclusionLigneIds, ligne, mode);
    }

    /**
     * 1ʳᵉ facture du mois : réutilise la facture validée — pose le mois choisi,
     * insère ses lignes PRINCIPALE depuis la proforma (montants validés).
     * Montant inchangé : montant de la facture validée.
     */
    private FactureValideeResponse creerPremiereFactureMensuelle(FactureValidee generale,
                                                                 Facture proforma,
                                                                 DemandeService demande,
                                                                 java.time.YearMonth moisAnnee,
                                                                 java.time.LocalDate moisDebut,
                                                                 String moisLabel,
                                                                 LocalDate dateEmission,
                                                                 String commentaire,
                                                                 List<Integer> inclusionLigneIds,
                                                                 LigneService ligne,
                                                                 List<com.cabex.backend.facture.entity.FactureValidee> mensuels) {
        List<LigneService> lignesProforma = ligneRepository.findByDemandeIdOrderByIdAsc(demande.getId()).stream()
                .filter(l -> l.getFacture() != null && l.getFacture().getId().equals(proforma.getId()))
                .toList();
        List<com.cabex.backend.facture.entity.FactureValideeLigne> lignesFacture = new ArrayList<>();
        for (LigneService l : lignesProforma) {
            lignesFacture.add(com.cabex.backend.facture.entity.FactureValideeLigne.builder()
                    .factureValidee(generale)
                    .ligneService(l)
                    .designation(designationLigneMensuelle(l))
                    .montant(montantLigne(l))
                    .type("PRINCIPALE")
                    .build());
        }
        List<String> inclusionsNote = new ArrayList<>();
        List<String> fabriquer = fabriquerInclusions(demande, ligne, inclusionLigneIds, lignesFacture,
                inclusionsNote, generale);
        generale.setMois(moisDebut);
        if (generale.getLignes() != null) {
            generale.getLignes().clear();
        } else {
            generale.setLignes(new HashSet<>());
        }
        for (com.cabex.backend.facture.entity.FactureValideeLigne fvl : lignesFacture) {
            fvl.setFactureValidee(generale);
            generale.getLignes().add(fvl);
        }
        generale = factureValideeRepository.save(generale);
        String note = "Facture mensuelle de " + moisLabel + " créée : "
                + generale.getReferenceFactureValidee()
                // + " — facture " + generale.getReferenceFactureValidee()
                // + ", mois " + moisLabel + ", proforma " + proforma.getReferenceFacture()
                // + ", demande " + demande.getReferenceDemande()
                + (inclusionsNote.isEmpty() ? "" : " + " + inclusionsNote.size() + " élément(s) inclus : "
                        + String.join(" ; ", inclusionsNote))
                + (commentaire != null && !commentaire.isBlank() ? " — " + commentaire.trim() : "");
        ajouterHistoriqueLigne(ligne, ligne.getStatut(), note);
        String statutCourantNote = statutActuelDemande(demande.getId());
        ajouterHistoriqueDemande(demande,
                statutCourantNote != null ? statutCourantNote : DEMANDE_EN_ATTENTE,
                note);
        auditService.log(AuditActions.CREATE, "FACTURE", "FactureValidee",
                generale.getId() != null ? Long.valueOf(generale.getId()) : null,
                generale.getReferenceFactureValidee(), note);
        return toFactureValideeResponse(generale);
    }

    /**
     * Factures du mois suivantes : nouvelle facture validée, montant = Σ tarifs validés
     * des abonnements actifs ; lignes PRINCIPALE = ces abonnements uniquement.
     */
    private FactureValideeResponse creerFactureMensuelleSuivante(FactureValidee generale,
                                                                 Facture proforma,
                                                                 DemandeService demande,
                                                                 java.time.YearMonth moisAnnee,
                                                                 java.time.LocalDate moisDebut,
                                                                 String moisLabel,
                                                                 LocalDate dateEmission,
                                                                 String commentaire,
                                                                 List<Integer> inclusionLigneIds,
                                                                 LigneService ligne,
                                                                 String mode) {
        List<LigneService> lignesActives = ligneRepository.findByDemandeId(demande.getId()).stream()
                .filter(l -> LigneServiceService.CATEGORIE_EXTERNALISATION.equalsIgnoreCase(l.getCategorie())
                        && LigneServiceService.ABONNEMENT_MENSUEL.equalsIgnoreCase(l.getTypePrestation()))
                .filter(l -> LigneServiceService.LIGNE_EN_COURS.equals(l.getStatut())
                        || LigneServiceService.LIGNE_PARTIEL.equals(l.getStatut()))
                .collect(java.util.stream.Collectors.toList());
        if (!MODE_UNIQUE.equals(mode)) {
            lignesActives = lignesActives.stream()
                    .filter(l -> l.getId().equals(ligne.getId()))
                    .collect(java.util.stream.Collectors.toList());
        }
        if (lignesActives.isEmpty()) {
            throw new BusinessException(
                    "Aucun abonnement actif dans cette demande : impossible de créer la facture du mois");
        }

        List<com.cabex.backend.facture.entity.FactureValideeLigne> lignesFacture = new ArrayList<>();
        BigDecimal montantTotal = BigDecimal.ZERO;
        for (LigneService l : lignesActives) {
            BigDecimal tarif = montantLigne(l);
            if (tarif != null) {
                montantTotal = montantTotal.add(tarif);
            }
            String nomServiceAbo = l.getService() != null ? l.getService().getNomService() : null;
            lignesFacture.add(com.cabex.backend.facture.entity.FactureValideeLigne.builder()
                    .ligneService(l)
                    .designation("Abonnement mensuel" + (nomServiceAbo != null ? " — " + nomServiceAbo : ""))
                    .montant(tarif)
                    .type("PRINCIPALE")
                    .build());
        }
        List<String> inclusionsNote = new ArrayList<>();
        List<String> inclusionsCreees = fabriquerInclusions(demande, ligne, inclusionLigneIds,
                lignesFacture, inclusionsNote, generale);

        Utilisateur validateur = currentUtilisateur();
        LocalDateTime valideLe = dateEmission.atStartOfDay();
        com.cabex.backend.facture.entity.FactureValidee child =
                com.cabex.backend.facture.entity.FactureValidee.builder()
                        .referenceFactureValidee(genererReferenceValidee(valideLe.getYear()))
                        .factureProforma(null)
                        .factureGenerale(generale)
                        .ligneService(lignesActives.size() == 1 ? lignesActives.get(0) : null)
                        .demande(demande)
                        .montant(montantTotal)
                        .validePar(validateur)
                        .valideLe(valideLe)
                        .mois(moisDebut)
                        .build();
        child.setLignes(new HashSet<>());
        for (com.cabex.backend.facture.entity.FactureValideeLigne fvl : lignesFacture) {
            fvl.setFactureValidee(child);
            child.getLignes().add(fvl);
        }
        child = factureValideeRepository.save(child);
        String note = "Facture du mois " + moisLabel + " "
                + child.getReferenceFactureValidee()
                // + " — mois " + moisLabel 
                // + " — facture " + child.getReferenceFactureValidee()
                // + " — facture générale " + generale.getReferenceFactureValidee()
                // + ", proforma " + proforma.getReferenceFacture()
                // + ", demande " + demande.getReferenceDemande()
                + (inclusionsNote.isEmpty() ? "" : " + " + inclusionsNote.size() + " élément(s) inclus : "
                        + String.join(" ; ", inclusionsNote))
                + (commentaire != null && !commentaire.isBlank() ? " — " + commentaire.trim() : "");
        ajouterHistoriqueLigne(ligne, ligne.getStatut(), note);
        String statutCourantNote = statutActuelDemande(demande.getId());
        ajouterHistoriqueDemande(demande,
                statutCourantNote != null ? statutCourantNote : DEMANDE_EN_ATTENTE,
                note);
        auditService.log(AuditActions.CREATE, "FACTURE", "FactureValidee",
                child.getId() != null ? Long.valueOf(child.getId()) : null,
                child.getReferenceFactureValidee(), note);
        return toFactureValideeResponse(child);
    }

    /**
     * Ajoute les lignes inclusibles (RAPPEL, montant NON inclus) à la facture mensuelle ;
     * alimente la note d'audit. Renvoie la liste des identifiants réservés (inutilisée).
     */
    private List<String> fabriquerInclusions(DemandeService demande,
                                             LigneService ligne,
                                             List<Integer> inclusionLigneIds,
                                             List<com.cabex.backend.facture.entity.FactureValideeLigne> lignesFacture,
                                             List<String> inclusionsNote,
                                             FactureValidee generale) {
        List<String> resultat = new ArrayList<>();
        if (inclusionLigneIds == null || inclusionLigneIds.isEmpty()) {
            return resultat;
        }
        Integer societeId = demande.getSociete() != null ? demande.getSociete().getId() : null;
        List<Integer> idsVus = new ArrayList<>();
        for (Integer inclusionId : inclusionLigneIds) {
            if (inclusionId == null) {
                continue;
            }
            if (idsVus.contains(inclusionId)) {
                throw new BusinessException(
                        "La ligne n° " + inclusionId + " est incluse deux fois dans la facture");
            }
            idsVus.add(inclusionId);
            if (inclusionId.equals(ligne.getId())) {
                throw new BusinessException(
                        "La ligne d'abonnement est déjà la ligne principale de la facture");
            }
            LigneService inclusion = ligneRepository.findById(inclusionId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            ErrorMessages.introuvable("Ligne de service", inclusionId)));
            if (inclusion.getDemande() == null
                    || inclusion.getDemande().getSociete() == null
                    || societeId == null
                    || !inclusion.getDemande().getSociete().getId().equals(societeId)) {
                throw new BusinessException(
                        "L'élément n° " + inclusionId
                                + " n'appartient pas à la même société (client)");
            }
            InclusionDisponibleResponse candidat = inclusionPourLigne(inclusion,
                    statutActuelDemande(inclusion.getDemande().getId()));
            if (candidat == null) {
                throw new BusinessException(
                        "L'élément n° " + inclusionId
                                + " n'est pas reprenable dans la facture "
                                + "(déjà soldé, ou demande terminée/annulée)");
            }
            lignesFacture.add(com.cabex.backend.facture.entity.FactureValideeLigne.builder()
                    .factureValidee(generale)
                    .ligneService(inclusion)
                    .designation(candidat.designation())
                    .montant(candidat.reste())
                    .type("RAPPEL")
                    .build());
            inclusionsNote.add(candidat.designation() + " (" + candidat.reste() + ")");
        }
        return resultat;
    }

    /**
     * Supprime une facture du mois d'abonnement — autorisée uniquement    /**
     * Supprime une facture du mois d'abonnement — autorisée uniquement
     * si aucun paiement n'a été enregistré dessus (payée = 0).
     * Les lignes de la facture sont supprimées en cascade (orphanRemoval).
     */
    @Transactional
    public void supprimerFactureMensuelleAbonnement(Integer factureValideeId) {
        com.cabex.backend.facture.entity.FactureValidee fv = factureValideeRepository
                .findById(factureValideeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Facture validée", factureValideeId)));
        if (fv.getFactureProforma() != null) {
            throw new BusinessException(
                    "La facture validée ne peut pas être supprimée : elle est la facture du 1er mois");
        }
        if (fv.getMois() == null) {
            throw new BusinessException(
                    "Seule une facture du mois d'abonnement peut être supprimée (mois facturé requis)");
        }
        BigDecimal payee = paiementRepository.sommePayeeParFactureValidee(fv.getId());
        if (payee != null && payee.signum() > 0) {
            throw new BusinessException(
                    "La facture " + fv.getReferenceFactureValidee()
                            + " ne peut pas être supprimée : un paiement de " + payee
                            + " MGA a déjà été enregistré dessus");
        }
        String ref = fv.getReferenceFactureValidee();
        LigneService ligne = fv.getLigneService();
        DemandeService demande = fv.getDemande();
        factureValideeRepository.delete(fv);
        if (ligne != null) {
            ajouterHistoriqueLigne(ligne,
                    ligne.getStatut() != null ? ligne.getStatut() : "EN_COURS",
                    "Facture mensuelle supprimée : " + ref);
        }
        if (demande != null) {
            String statutDemande = statutActuelDemande(demande.getId());
            ajouterHistoriqueDemande(demande,
                    statutDemande != null ? statutDemande : DEMANDE_EN_ATTENTE,
                    "Facture mensuelle supprimée : " + ref);
        }
        auditService.log(AuditActions.DELETE, "FACTURE", "FactureValidee",
                Long.valueOf(factureValideeId), ref, null);
    }

    /**
     * Éléments impayés (prestation / débours) d'une demande pouvant être
     * repris dans la facture mensuelle : demande EN_COURS, montant dû > 0.
     */
    @Transactional(readOnly = true)
    public List<InclusionDisponibleResponse> inclusionsDisponibles(Integer demandeId) {
        DemandeService demande = verifierDemande(demandeId);
        if (demande.getSociete() == null) {
            return List.of();
        }
        List<DemandeService> demandes = demandeRepository
                .findBySocieteIdAndActifTrueOrderByIdAsc(demande.getSociete().getId());
        List<InclusionDisponibleResponse> resultat = new ArrayList<>();
        for (DemandeService d : demandes) {
            String statut = statutActuelDemande(d.getId());
            if ("TERMINEE".equals(statut) || "ANNULEE".equals(statut)) {
                continue;
            }
            List<LigneService> lignes = ligneRepository.findByDemandeIdOrderByIdAsc(d.getId());
            for (LigneService l : lignes) {
                InclusionDisponibleResponse candidat = inclusionPourLigne(l, statut);
                if (candidat != null) {
                    resultat.add(candidat);
                }
            }
        }
        return resultat;
    }

    /** Calcule la part payable (le reste) d'une ligne, ou null si elle n'est pas reprenable. */
    private InclusionDisponibleResponse inclusionPourLigne(LigneService inclusion,
                                                            String statutDemande) {
        if ("TERMINEE".equals(statutDemande) || "ANNULEE".equals(statutDemande)) {
            return null;
        }
        if (!"EN_COURS".equals(inclusion.getStatut())
                && !"PARTIEL".equals(inclusion.getStatut())
                && !"NON_PAYEE".equals(inclusion.getStatut())) {
            return null;
        }
        BigDecimal paye = paiementsPourLigne(inclusion);
        String designation;
        if (LigneServiceService.estDebours(inclusion)) {
            designation = "Débours — "
                    + (inclusion.getDesignationDebours() != null
                            ? inclusion.getDesignationDebours()
                            : "n° " + inclusion.getId());
        } else if (LigneServiceService.CATEGORIE_EXTERNALISATION.equalsIgnoreCase(inclusion.getCategorie())
                && LigneServiceService.PRESTATION.equalsIgnoreCase(inclusion.getTypePrestation())) {
            String nomService = inclusion.getService() != null
                    ? inclusion.getService().getNomService() : "Prestation";
            designation = "Prestation — " + nomService;
        } else {
            return null;
        }
        BigDecimal attendu = attenduPourLigne(inclusion);
        if (attendu == null) {
            attendu = BigDecimal.ZERO;
        }
        BigDecimal reste = attendu.subtract(paye).max(BigDecimal.ZERO);
        if (reste.signum() <= 0) {
            return null;
        }
        return new InclusionDisponibleResponse(inclusion.getId(),
                inclusion.getDemande().getId(),
                inclusion.getDemande().getReferenceDemande(),
                designation,
                LigneServiceService.estDebours(inclusion) ? "DEBOURS" : "PRESTATION",
                reste);
    }

    /**
     * Montant attendu d'une ligne : le montant validé de LA LIGNE —
     * montant du débours (fixé) ou tarif validé (mis à jour à la validation
     * de la proforma). N'utilise jamais la facture générale (partagée avec
     * les autres services en mode UNIQUE).
     */
    private BigDecimal attenduPourLigne(LigneService l) {
        if (LigneServiceService.estDebours(l)) {
            return l.getMontantDebours() != null ? l.getMontantDebours() : BigDecimal.ZERO;
        }
        return l.getTarif() != null ? l.getTarif() : BigDecimal.ZERO;
    }

    /** Somme payée pour une ligne : facture générale (par service uniquement), enfants, débours et factures combinées. */
    private BigDecimal paiementsPourLigne(LigneService ligne) {
        BigDecimal paye = BigDecimal.ZERO;
        // En mode « facture générale unique », la facture est partagée entre les
        // services : son montant n'est attribuable à aucune ligne ; chaque
        // service paie sur sa propre facture enfant.
        if (ligne.getFacture() != null
                && !MODE_UNIQUE.equals(ligne.getFacture().getModeFacturation())) {
            com.cabex.backend.facture.entity.FactureValidee fv = factureValideeRepository
                    .findByFactureProformaId(ligne.getFacture().getId()).orElse(null);
            if (fv != null) {
                BigDecimal s = paiementRepository.sommePayeeParFactureValidee(fv.getId());
                paye = paye.add(s != null ? s : BigDecimal.ZERO);
            }
        }
        List<Integer> lieesIds = factureValideeRepository.findByLigneServiceId(ligne.getId()).stream()
                .filter(f -> f.getLignes() == null || f.getLignes().isEmpty())
                .map(com.cabex.backend.facture.entity.FactureValidee::getId)
                .toList();
        if (!lieesIds.isEmpty()) {
            BigDecimal s = paiementRepository.sommePayeeParFacturesValidees(lieesIds);
            paye = paye.add(s != null ? s : BigDecimal.ZERO);
        }
        BigDecimal sCombi = factureValideeLigneRepository.sommePayeeViaFacturesCombinees(ligne.getId());
        paye = paye.add(sCombi != null ? sCombi : BigDecimal.ZERO);
        return paye;
    }

    /**
     * Facture validée créée à la validation d'un montant DEBOURS
     * (facture sans proforma, liée à la ligne de débours). En mode
     * « facture générale unique », la facture générale validée y est
     * rattachée : la référence de la facture générale figure toujours
     * dans la facture du service.
     */
    @Transactional
    public FactureValidee creerFactureValideePourDebours(LigneService ligne, BigDecimal montant) {
        return creerFactureValideePourDebours(ligne, montant, null);
    }

    /** Variante avec date de validation saisie (défaut : date du jour si {@code null}). */
    @Transactional
    public FactureValidee creerFactureValideePourDebours(LigneService ligne, BigDecimal montant,
                                                         java.time.LocalDate dateValidation) {
        Utilisateur validateur = currentUtilisateur();
        LocalDateTime valideLe = dateValidation != null
                ? dateValidation.atStartOfDay()
                : LocalDateTime.now();
        com.cabex.backend.facture.entity.FactureValidee generale = null;
        if (ligne.getDemande() != null) {
            boolean modeUnique = factureRepository
                    .findByDemandeId(ligne.getDemande().getId()).stream()
                    .anyMatch(f -> MODE_UNIQUE.equals(f.getModeFacturation()));
            if (modeUnique) {
                generale = factureValideeRepository
                        .findByDemandeIdOrderByIdAsc(ligne.getDemande().getId())
                        .stream()
                        .filter(f -> f.getFactureProforma() != null)
                        .findFirst().orElse(null);
            }
        }
        FactureValidee creee = FactureValidee.builder()
                .referenceFactureValidee(genererReferenceValidee(valideLe.getYear()))
                .factureProforma(null)
                .factureGenerale(generale)
                .ligneService(ligne)
                .demande(ligne.getDemande())
                .montant(montant)
                .validePar(validateur)
                .valideLe(valideLe)
                .build();
        return factureValideeRepository.save(creee);
    }

    /**
     * Lignes de la facture validée à afficher : lignes du type ABONNEMENT_MENSUEL
     * créées à la facture, lignes de la proforma pour une facture générale validée,
     * ou une ligne unique pour un débours direct.
     */
    private List<FactureValideeLigneResponse> construireLignesFacture(FactureValidee fv,
                                                                      LigneService ligne) {
        // Facture enfant d'une « facture générale » validée (mode UNIQUE) :
        // facture mono-ligne pour le paiement (PRESTATION / débours / création...).
        if (fv.getFactureGenerale() != null && fv.getMois() == null && ligne != null) {
            String designation;
            if (LigneServiceService.estDebours(ligne)) {
                designation = "Débours — " + (ligne.getDesignationDebours() != null
                        ? ligne.getDesignationDebours() : "n° " + ligne.getId());
            } else {
                designation = DemandeMapper.libelleLigne(ligne);
                if (designation == null || designation.isBlank()) {
                    designation = ligne.getService() != null
                            ? ligne.getService().getNomService() : "Service " + ligne.getId();
                }
            }
            String nomService = ligne.getService() != null ? ligne.getService().getNomService() : null;
            return List.of(new FactureValideeLigneResponse(
                    null,
                    ligne.getId(),
                    ligne.getDemande() != null ? ligne.getDemande().getReferenceDemande() : null,
                    designation,
                    fv.getMontant() != null ? fv.getMontant() : BigDecimal.ZERO,
                    "PRINCIPALE",
                    nomService,
                    ligne.getCategorie(),
                    ligne.getTypePrestation()));
        }
        // Facture mensuelle d'un abonnement sans lignes persistées (données anciennes) :
        // une ligne par abonnement lié directement à la facture.
        if ((fv.getLignes() == null || fv.getLignes().isEmpty())
                && ligne != null && com.cabex.backend.demande.service.LigneServiceService.ABONNEMENT_MENSUEL
                        .equalsIgnoreCase(ligne.getTypePrestation())) {
            String nomService = ligne.getService() != null ? ligne.getService().getNomService() : null;
            String nomAbonnement = nomService != null && !nomService.isBlank()
                    ? nomService.trim() : "Abonnement mensuel";
            return List.of(new FactureValideeLigneResponse(
                    null,
                    ligne.getId(),
                    ligne.getDemande() != null ? ligne.getDemande().getReferenceDemande() : null,
                    "Abonnement mensuel — " + nomAbonnement,
                    ligne.getTarif() != null ? ligne.getTarif() : BigDecimal.ZERO,
                    "PRINCIPALE",
                    nomService,
                    ligne.getCategorie(),
                    ligne.getTypePrestation()));
        }
        // Lignes enfants (facture combinée du mois).
        if (fv.getLignes() != null && !fv.getLignes().isEmpty()) {
            return fv.getLignes().stream()
                    .sorted(Comparator.comparing(
                            com.cabex.backend.facture.entity.FactureValideeLigne::getId,
                            Comparator.nullsLast(Comparator.naturalOrder())))
                    .map(l -> {
                        LigneService ls = l.getLigneService();
                        return new FactureValideeLigneResponse(
                                l.getId(),
                                ls != null ? ls.getId() : null,
                                ls != null && ls.getDemande() != null
                                        ? ls.getDemande().getReferenceDemande() : null,
                                l.getDesignation(),
                                l.getMontant(),
                                l.getType() != null ? l.getType() : "PRINCIPALE",
                                ls != null && ls.getService() != null
                                        ? ls.getService().getNomService() : null,
                                ls != null ? ls.getCategorie() : null,
                                ls != null ? ls.getTypePrestation() : null);
                    })
                    .toList();
        }
        // Facture générale (proforma validée) : une ligne par ligne de la proforma.
        if (fv.getFactureProforma() != null && fv.getFactureProforma().getDemande() != null) {
            List<LigneService> lignesProforma = ligneRepository
                    .findByDemandeIdOrderByIdAsc(fv.getFactureProforma().getDemande().getId()).stream()
                    .filter(l -> l.getFacture() != null
                            && l.getFacture().getId().equals(fv.getFactureProforma().getId()))
                    .toList();
            return lignesProforma.stream()
                    .map(l -> {
                        String nomService = l.getService() != null ? l.getService().getNomService()
                                : DemandeMapper.libelleLigne(l);
                        return new FactureValideeLigneResponse(
                                null,
                                l.getId(),
                                fv.getFactureProforma().getDemande().getReferenceDemande(),
                                nomService,
                                l.getTarif() != null ? l.getTarif() : l.getTarifProforma(),
                                "PRINCIPALE",
                                l.getService() != null ? l.getService().getNomService() : null,
                                l.getCategorie(),
                                l.getTypePrestation());
                    })
                    .toList();
        }
        // Débours : une seule ligne reprenant la désignation du débours.
        if (ligne != null && LigneServiceService.estDebours(ligne)) {
            return List.of(new FactureValideeLigneResponse(
                    null,
                    ligne.getId(),
                    ligne.getDemande() != null ? ligne.getDemande().getReferenceDemande() : null,
                    "Débours — " + (ligne.getDesignationDebours() != null
                            ? ligne.getDesignationDebours() : "Débours"),
                    fv.getMontant() != null ? fv.getMontant() : BigDecimal.ZERO,
                    "PRINCIPALE",
                    null,
                    ligne.getCategorie(),
                    ligne.getTypePrestation()));
        }
        return List.of();
    }

    /**
     * Ligne de service liée à la facture validée : la ligne directe (enfant),
     * ou la première ligne de la proforma (facture générale proforma validée).
     */
    private LigneService resolveLignePourValidee(FactureValidee fv) {
        LigneService ligne = fv.getLigneService();
        if (ligne == null && fv.getFactureProforma() != null
                && fv.getFactureProforma().getDemande() != null) {
            List<LigneService> lignesProforma = ligneRepository
                    .findByDemandeIdOrderByIdAsc(fv.getFactureProforma().getDemande().getId()).stream()
                    .filter(l -> l.getFacture() != null
                            && l.getFacture().getId().equals(fv.getFactureProforma().getId()))
                    .toList();
            ligne = lignesProforma.isEmpty() ? null : lignesProforma.get(0);
        }
        return ligne;
    }

    /**
     * Lignes liées à une facture validée pour l'objet du reçu : la ligne directe
     * (facture enfant / débours), sinon les lignes de la proforma validée
     * (facture générale), sinon les lignes de la facture générale liée à une
     * facture du mois (facture mensuelle) ; sinon liste vide (« Facture générale »).
     */
    private List<LigneService> lignesLieesValidee(FactureValidee fv) {
        if (fv.getLigneService() != null) {
            return List.of(fv.getLigneService());
        }
        List<LigneService> proformaLignes = lignesDeLaProforma(fv.getFactureProforma());
        if (!proformaLignes.isEmpty()) {
            return proformaLignes;
        }
        // Facture du mois (facture mensuelle) : retomber sur la facture générale liée.
        FactureValidee generale = fv.getFactureGenerale();
        if (generale != null) {
            List<LigneService> generaleLignes = lignesDeLaProforma(generale.getFactureProforma());
            if (!generaleLignes.isEmpty()) {
                return generaleLignes;
            }
            if (generale.getLigneService() != null) {
                return List.of(generale.getLigneService());
            }
        }
        return List.of();
    }

    /** Lignes de la proforma portée par une facture validée (ordre de la demande). */
    private List<LigneService> lignesDeLaProforma(Facture proforma) {
        if (proforma == null || proforma.getDemande() == null) {
            return List.of();
        }
        Integer demandeId = proforma.getDemande().getId();
        Integer proformaId = proforma.getId();
        if (demandeId == null || proformaId == null) {
            return List.of();
        }
        return ligneRepository.findByDemandeIdOrderByIdAsc(demandeId).stream()
                .filter(l -> l.getFacture() != null && proformaId.equals(l.getFacture().getId()))
                .toList();
    }

    /**
     * Objet le plus précis d'une facture validée pour le reçu de paiement :
     * nom du service, désignation du débours, services facturés (générale multi-services),
     * ou « Facture générale » à défaut.
     */
    @Transactional(readOnly = true)
    public ObjetFactureValideeResponse objetFactureValidee(Integer factureValideeId) {
        FactureValidee fv = factureValideeRepository.findById(factureValideeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Facture validée", factureValideeId)));
        return objetFactureValidee(fv);
    }

    /**
     * Agrégats par facture validée pour un lot de demandes (situation de règlement) :
     * demande.id, f.id, montant, payé actif, f.valideLe, f.mois.
     */
    @Transactional(readOnly = true)
    public List<Object[]> facturesAgregeesPourDemandes(List<Integer> demandeIds) {
        if (demandeIds == null || demandeIds.isEmpty()) {
            return List.of();
        }
        return factureValideeRepository.facturesAgregees(demandeIds);
    }

    /** Variante interne : la facture validée est déjà chargée (contexte transactionnel). */
    public ObjetFactureValideeResponse objetFactureValidee(FactureValidee fv) {
        if (fv == null) {
            return null;
        }
        // 1) Lignes persistées de la facture (factures du mois, facture combinée) :
        //    désignation figée à la création, source de vérité.
        List<com.cabex.backend.facture.entity.FactureValideeLigne> principales = fv.getLignes() == null
                ? List.of()
                : fv.getLignes().stream()
                        .filter(l -> l.getType() == null
                                || "PRINCIPALE".equalsIgnoreCase(l.getType()))
                        .sorted(Comparator.comparing(
                                com.cabex.backend.facture.entity.FactureValideeLigne::getId,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                        .toList();
        List<String> designationsPersistees = principales.stream()
                .map(l -> l.getDesignation() != null ? l.getDesignation().trim() : null)
                .filter(d -> d != null && !d.isBlank())
                .distinct()
                .toList();

        boolean tousDebours;
        int nbLignes;
        List<String> designations;
        if (!designationsPersistees.isEmpty()) {
            designations = designationsPersistees;
            tousDebours = principales.stream().allMatch(l -> l.getLigneService() != null
                    && LigneServiceService.estDebours(l.getLigneService()));
            nbLignes = principales.size();
        } else {
            // 2) Ligne directe (enfant / débours) ou lignes de la proforma (facture générale).
            List<LigneService> lignes = lignesLieesValidee(fv);
            designations = lignes.stream()
                    .map(FactureService::designationLigne)
                    .filter(d -> d != null && !d.isBlank())
                    .distinct()
                    .toList();
            tousDebours = !lignes.isEmpty()
                    && lignes.stream().allMatch(LigneServiceService::estDebours);
            nbLignes = lignes.size();
        }

        String libelle;
        String objet;
        if (designations.isEmpty()) {
            String refDemande = fv.getDemande() != null ? fv.getDemande().getReferenceDemande() : null;
            objet = refDemande != null ? "Facture générale — " + refDemande : "Facture générale";
            libelle = "Objet de la facture";
        } else {
            objet = String.join(", ", designations);
            if (tousDebours) {
                libelle = "Désignation du débours";
            } else if (nbLignes == 1) {
                libelle = "Nom du service";
            } else {
                libelle = "Services facturés";
            }
        }
        return new ObjetFactureValideeResponse(libelle, objet);
    }

    /** Type sous-jacent d'une facture générale (PRESTATION / DEBOURS / ABONNEMENT_MENSUEL), ou le type propre d'un enfant. */
    private String typeObjetFiche(FactureValidee fv, LigneService ligne) {
        if (fv.getFactureGenerale() != null) {
            return typeFactureValidee(fv, ligne);
        }
        if (ligne != null && LigneServiceService.estDebours(ligne)) {
            return "DEBOURS";
        }
        if (ligne != null && LigneServiceService.ABONNEMENT_MENSUEL
                .equalsIgnoreCase(ligne.getTypePrestation())) {
            return "ABONNEMENT_MENSUEL";
        }
        if (ligne != null) {
            return "PRESTATION";
        }
        if (fv.getFactureProforma() == null) {
            return "DEBOURS";
        }
        return "GENERALE";
    }

    /** Type de la facture validée : GENERALE (proforma validée), sinon enfant lié à la générale. */
    private String typeFactureValidee(FactureValidee fv, LigneService ligne) {
        if (fv.getFactureGenerale() != null) {
            if (fv.getMois() != null) {
                return "ABONNEMENT_MENSUEL";
            } else if (ligne != null && LigneServiceService.estDebours(ligne)) {
                return "DEBOURS";
            } else if (ligne != null && ligne.getTypePrestation() != null) {
                return ligne.getTypePrestation();
            } else if (ligne != null && ligne.getService() != null
                    && ligne.getService().getTypeService() != null
                    && !"STANDARD".equalsIgnoreCase(ligne.getService().getTypeService())) {
                return ligne.getService().getTypeService();
            } else {
                return "PRESTATION";
            }
        } else if (fv.getMois() != null) {
            return "ABONNEMENT_MENSUEL";
        } else if (fv.getFactureProforma() == null) {
            return "DEBOURS";
        } else {
            return "GENERALE";
        }
    }

    /**
     * Détail des services facturés dans la facture (type + désignation lisible).
     * Chaque ligne de la facture est listée — y compris la mensuelle combinée ;
     * les lignes « à titre de rappel » sont exclues (elles se règlent sur leur
     * propre facture validée). Le mois facturé est ajouté pour l'abonnement.
     */
    private List<ObjetLigne> objetsFicheFacture(FactureValidee fv, LigneService ligne) {
        LocalDate mois = fv != null ? fv.getMois() : null;
        String moisLabel = mois != null ? frenchMonth(mois) : null;
        List<ObjetLigne> objets = new ArrayList<>();
        for (FactureValideeLigneResponse l : construireLignesFacture(fv, ligne)) {
            if (l == null || (l.type() != null && "RAPPEL".equalsIgnoreCase(l.type()))) {
                continue;
            }
            String type = typeObjetLigne(l.categorie(), l.typePrestation());
            String designation = normalizeDesignationObjetFiche(l.designation());
            if ("ABONNEMENT_MENSUEL".equals(type) && moisLabel != null) {
                designation = designation + " (" + moisLabel + ")";
            }
            objets.add(new ObjetLigne(type, designation));
        }
        return objets;
    }

    private static String typeObjetLigne(String categorie, String typePrestation) {
        if (categorie != null && "DEBOURS".equalsIgnoreCase(categorie)) {
            return "DEBOURS";
        }
        if (typePrestation != null && "ABONNEMENT_MENSUEL".equalsIgnoreCase(typePrestation)) {
            return "ABONNEMENT_MENSUEL";
        }
        return "PRESTATION";
    }

    private static String normalizeDesignationObjetFiche(String designation) {
        if (designation == null) {
            return "—";
        }
        String trimmed = designation.trim();
        String lower = trimmed.toLowerCase(java.util.Locale.FRANCE);
        for (String prefix : List.of("abonnement mensuel — ", "abonnement mensuel - ",
                "débours — ", "débours - ", "débours : ")) {
            if (lower.startsWith(prefix)) {
                return trimmed.substring(prefix.length()).trim();
            }
        }
        return trimmed;
    }

    private static String frenchMonth(LocalDate mois) {
        if (mois == null) {
            return "";
        }
        return java.time.format.DateTimeFormatter
                .ofPattern("MMMM yyyy", java.util.Locale.FRANCE).format(mois);
    }

    /**
     * Objets détaillés de la facture validée (onglet Facturation, reçu, détail paiement) :
     * toutes les lignes facturées avec leur type + désignation (mois inclus pour l'abonnement).
     */
    public List<ObjetLigne> objetsFactureValidee(FactureValidee fv) {
        if (fv == null) {
            return List.of();
        }
        return objetsFicheFacture(fv, resolveLignePourValidee(fv));
    }

    private String objetFicheFacture(FactureValidee fv, LigneService ligne) {
        if (ligne != null) {
            if (LigneServiceService.estDebours(ligne)) {
                String d = ligne.getDesignationDebours();
                return d != null && !d.isBlank() ? d.trim() : "Débours";
            }
            String nom = ligne.getService() != null ? ligne.getService().getNomService() : null;
            return nom != null && !nom.isBlank() ? nom.trim() : DemandeMapper.libelleLigne(ligne);
        }
        if (fv.getDemande() != null && fv.getDemande().getReferenceDemande() != null) {
            return "Facture générale — " + fv.getDemande().getReferenceDemande();
        }
        return "Facture générale";
    }

    private FactureValideeFicheResponse toFicheResponse(FactureValidee fv, List<Paiement> paiements) {
        BigDecimal paye = paiements.stream()
                .map(Paiement::getMontantPaye)
                .filter(m -> m != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal montant = fv.getMontant() != null ? fv.getMontant() : BigDecimal.ZERO;
        BigDecimal reste = montant.subtract(paye).max(BigDecimal.ZERO);

        LigneService ligne = resolveLignePourValidee(fv);
        List<FactureValideeFicheResponse.PaiementFicheItem> items = paiements.stream()
                .map(p -> new FactureValideeFicheResponse.PaiementFicheItem(
                        p.getId(),
                        p.getReferencePaiement(),
                        p.getModePaiement() != null ? p.getModePaiement().getLibelle() : null,
                        p.getModePaiement() != null ? p.getModePaiement().getCode() : null,
                        p.getDatePaiement(),
                        p.getMontantPaye(),
                        p.getReferenceVirement(),
                        p.getBanque(),
                        p.getNumeroCheque(),
                        p.getCommentaire(),
                        p.getCreatedBy() != null
                                ? p.getCreatedBy().getPrenom() + " " + p.getCreatedBy().getNom() : null))
                .toList();
        return new FactureValideeFicheResponse(
                fv.getId(),
                fv.getReferenceFactureValidee(),
                typeFactureValidee(fv, ligne),
                fv.getFactureGenerale() != null ? fv.getFactureGenerale().getId() : null,
                fv.getFactureGenerale() != null ? fv.getFactureGenerale().getReferenceFactureValidee() : null,
                fv.getDemande() != null ? fv.getDemande().getId() : null,
                fv.getDemande() != null ? fv.getDemande().getReferenceDemande() : null,
                objetFicheFacture(fv, ligne),
                typeObjetFiche(fv, ligne),
                fv.getMois() != null
                        ? java.time.format.DateTimeFormatter.ofPattern("yyyy-MM").format(fv.getMois()) : null,
                montant,
                paye,
                reste,
                fv.getValideLe() != null ? fv.getValideLe().toLocalDate() : null,
                items,
                objetsFicheFacture(fv, ligne));
    }

    /**
     * Facturation complète d'un client : toutes les factures validées liées au client
     * depuis son enregistrement, de la plus ancienne à la plus récente, paiements inclus.
     */
    @Transactional(readOnly = true)
    public List<FactureValideeFicheResponse> listerFacturationParClient(Integer societeId) {
        List<FactureValidee> fvs = factureValideeRepository.findBySocieteId(societeId);
        if (fvs.isEmpty()) {
            return List.of();
        }
        Map<Integer, List<Paiement>> parFv = paiementRepository.findBySocieteIdForFacturation(societeId)
                .stream()
                .collect(Collectors.groupingBy(p -> p.getFactureValidee().getId()));
        return fvs.stream()
                .map(fv -> toFicheResponse(fv, parFv.getOrDefault(fv.getId(), List.of())))
                .toList();
    }

    private FactureValideeResponse toFactureValideeResponse(FactureValidee fv) {
        BigDecimal paye = fv.getId() != null ? paiementRepository.sommePayeeParFactureValidee(fv.getId()) : BigDecimal.ZERO;
        if (paye == null) {
            paye = BigDecimal.ZERO;
        }
        BigDecimal montant = fv.getMontant() != null ? fv.getMontant() : BigDecimal.ZERO;
        BigDecimal reste = montant.subtract(paye).max(BigDecimal.ZERO);

        LigneService ligne = resolveLignePourValidee(fv);
        String libelleLigne;
        if (ligne != null && LigneServiceService.estDebours(ligne)) {
            libelleLigne = ligne.getDesignationDebours() != null ? ligne.getDesignationDebours() : "Débours";
        } else if (ligne != null) {
            libelleLigne = DemandeMapper.libelleLigne(ligne);
        } else {
            libelleLigne = null;
        }
        String type = typeFactureValidee(fv, ligne);
        String referenceProforma;
        if (fv.getFactureProforma() != null) {
            referenceProforma = fv.getFactureProforma().getReferenceFacture();
        } else if (fv.getFactureGenerale() != null && fv.getFactureGenerale().getFactureProforma() != null) {
            referenceProforma = fv.getFactureGenerale().getFactureProforma().getReferenceFacture();
        } else {
            referenceProforma = null;
        }
        List<FactureValideeLigneResponse> lignesResp = construireLignesFacture(fv, ligne);
        List<com.cabex.backend.facture.dto.FactureProformaLigneResponse> lignesProformaResp =
                lignesProformaPourValidee(fv);
        String nomService = ligne != null && ligne.getService() != null
                ? ligne.getService().getNomService() : null;
        return new FactureValideeResponse(
                fv.getId(),
                fv.getReferenceFactureValidee(),
                referenceProforma,
                fv.getFactureGenerale() != null ? fv.getFactureGenerale().getReferenceFactureValidee() : null,
                fv.getFactureGenerale() != null ? fv.getFactureGenerale().getId() : null,
                fv.getDemande() != null ? fv.getDemande().getId() : null,
                fv.getDemande() != null ? fv.getDemande().getReferenceDemande() : null,
                fv.getLigneService() != null ? fv.getLigneService().getId() : null,
                libelleLigne,
                nomService,
                montant,
                paye,
                reste,
                type,
                fv.getValidePar() != null
                        ? fv.getValidePar().getPrenom() + " " + fv.getValidePar().getNom() : null,
                fv.getValideLe(),
                lignesResp,
                fv.getMois() != null
                        ? java.time.format.DateTimeFormatter.ofPattern("yyyy-MM").format(fv.getMois())
                        : null,
                fv.getFactureProforma() != null
                        ? fv.getFactureProforma().getModeFacturation() : null,
                lignesProformaResp);
    }

    /**
     * Lignes de la facture validée « générale » — la proforma associée,
     * avec le tarif validé (ligne_service.tarif). Les factures validées
     * orchestrées depuis une proforma utilisent ce même jeu de lignes.
     */
    private List<com.cabex.backend.facture.dto.FactureProformaLigneResponse>
            lignesProformaPourValidee(com.cabex.backend.facture.entity.FactureValidee fv) {
        com.cabex.backend.facture.entity.Facture proforma = fv.getFactureProforma();
        if (proforma == null) {
            return java.util.List.of();
        }
        List<com.cabex.backend.facture.entity.FactureProformaLigne> persisted = proforma.getLignesProforma();
        if (persisted == null || persisted.isEmpty()) {
            return java.util.List.of();
        }
        return persisted.stream()
                .sorted(java.util.Comparator.comparing(
                        com.cabex.backend.facture.entity.FactureProformaLigne::getOrdre,
                        java.util.Comparator.nullsLast(Integer::compareTo)))
                .map(l -> {
                    LigneService ls = l.getLigneService();
                    BigDecimal pu = (ls != null && ls.getTarif() != null) ? ls.getTarif() : l.getPu();
                    return new com.cabex.backend.facture.dto.FactureProformaLigneResponse(
                            l.getOrdre(),
                            ls != null ? ls.getId() : null,
                            l.getDesignation(),
                            l.getCategorie(),
                            l.getTypePrestation(),
                            pu != null ? pu : BigDecimal.ZERO,
                            l.getQuantite() != null ? l.getQuantite() : BigDecimal.ONE,
                            pu != null ? pu : BigDecimal.ZERO,
                            l.getRemise() != null ? l.getRemise() : BigDecimal.ZERO,
                            pu != null ? pu : BigDecimal.ZERO);
                })
                .toList();
    }

    @Transactional
    public FactureResponse valider(Integer factureId, String commentaire) {
        return valider(factureId, commentaire, null, null);
    }

    @Transactional
    public FactureResponse valider(Integer factureId, String commentaire, BigDecimal montantValide) {
        return valider(factureId, commentaire, montantValide, null);
    }

    @Transactional
    public FactureResponse valider(Integer factureId, String commentaire, BigDecimal montantValide,
                                    List<com.cabex.backend.facture.dto.ValiderFactureLigneRequest> lignesValidees) {
        return valider(factureId, commentaire, montantValide, lignesValidees, null);
    }

    @Transactional
    public FactureResponse valider(Integer factureId, String commentaire, BigDecimal montantValide,
                                    List<com.cabex.backend.facture.dto.ValiderFactureLigneRequest> lignesValidees,
                                    LocalDate dateValidation) {
        Facture facture = getFacture(factureId);
        if (!FACTURE_PROFORMA.equals(facture.getStatut())) {
            throw new BusinessException(
                    "Seule une facture proforma peut être validée (statut actuel : "
                            + facture.getStatut() + ")");
        }
        if (factureValideeRepository.existsByFactureProformaId(facture.getId())) {
            throw new BusinessException("Cette facture proforma a déjà été validée");
        }
        List<LigneService> lignesLignees = ligneRepository.findByDemandeId(facture.getDemande().getId()).stream()
                .filter(l -> l.getFacture() != null && l.getFacture().getId().equals(facture.getId()))
                .toList();

        // --- Validation par ligne : chaque tarif de ligne devient le tarif validé ---
        BigDecimal montantFinal;
        if (lignesValidees != null && !lignesValidees.isEmpty()) {
            if (lignesValidees.size() != lignesLignees.size()) {
                throw new BusinessException(
                        "La liste des lignes validées (" + lignesValidees.size()
                                + ") ne correspond pas à la facture (" + lignesLignees.size() + " ligne(s))");
            }
            for (com.cabex.backend.facture.dto.ValiderFactureLigneRequest req : lignesValidees) {
                if (req == null || req.ligneServiceId() == null) {
                    throw new BusinessException("Une ligne à valider ne peut pas être vide");
                }
                if (req.montant() == null || req.montant().signum() < 0) {
                    throw new BusinessException(
                            "Le montant validé d'une ligne doit être supérieur ou nul");
                }
                LigneService ligne = null;
                for (LigneService l : lignesLignees) {
                    if (l.getId() != null && l.getId().equals(req.ligneServiceId())) {
                        ligne = l;
                        break;
                    }
                }
                if (ligne == null) {
                    throw new BusinessException(
                            "La ligne " + req.ligneServiceId()
                                    + " n'appartient pas à la facture " + facture.getReferenceFacture());
                }
                if (LigneServiceService.estDebours(ligne)) {
                    // Montant du débours figé à la création : il ne peut pas
                    // être ajusté à la validation, seulement constaté.
                    BigDecimal attendu = ligne.getMontantDebours() != null
                            ? ligne.getMontantDebours() : BigDecimal.ZERO;
                    if (req.montant().compareTo(attendu) != 0) {
                        throw new BusinessException(
                                "Le montant du débours « "
                                        + (ligne.getDesignationDebours() != null
                                                ? ligne.getDesignationDebours() : "n° " + ligne.getId())
                                        + " » est figé à " + attendu
                                        + " : il ne peut pas être modifié à la validation");
                    }
                    ajouterHistoriqueLigne(ligne,
                            ligne.getStatut() != null ? ligne.getStatut() : LigneServiceService.LIGNE_EN_COURS,
                            "Débours figuré dans la facture proforma (montant figé) : " + attendu);
                    continue;
                }
                BigDecimal ancien = ligne.getTarif();
                ligne.setTarif(req.montant());
                ligneRepository.save(ligne);
                ajouterHistoriqueLigne(ligne,
                        ligne.getStatut() != null ? ligne.getStatut() : "TARIF_AJUSTE",
                        "Tarif ajusté à la validation : " + ancien + " → " + req.montant());
            }
            // Le montant total de la facture validée = somme des lignes après mise à jour.
            montantFinal = lignesLignees.stream()
                    .map(this::montantLigne)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        } else if (montantValide != null) {
            // Montant validé global (ancienne API) : sur une facture à une seule ligne,
            // le tarif de la ligne suit aussi la valeur validée. Pour un débours,
            // le montant reste figé à celui annoncé à la création.
            if (lignesLignees.size() == 1) {
                LigneService ligne = lignesLignees.get(0);
                if (LigneServiceService.estDebours(ligne)) {
                    BigDecimal attendu = ligne.getMontantDebours() != null
                            ? ligne.getMontantDebours() : BigDecimal.ZERO;
                    if (montantValide.compareTo(attendu) != 0) {
                        throw new BusinessException(
                                "Le montant du débours est figé à " + attendu
                                        + " : il ne peut pas être modifié à la validation");
                    }
                } else {
                    BigDecimal ancien = ligne.getTarif();
                    ligne.setTarif(montantValide);
                    ligneRepository.save(ligne);
                    ajouterHistoriqueLigne(ligne,
                            ligne.getStatut() != null ? ligne.getStatut() : "TARIF_AJUSTE",
                            "Tarif ajusté à la validation : " + ancien + " → " + montantValide);
                }
            }
            montantFinal = montantValide;
        } else {
            montantFinal = facture.getMontant();
        }
        if (montantFinal == null || montantFinal.signum() < 0) {
            throw new BusinessException("Le montant validé doit être supérieur ou nul");
        }
        Utilisateur validateur = currentUtilisateur();
        facture.setStatut(FACTURE_VALIDEE);
        factureRepository.save(facture);

        LocalDateTime valideLe = dateValidation != null
                ? dateValidation.atStartOfDay()
                : LocalDateTime.now();
        com.cabex.backend.facture.entity.FactureValidee validee =
                com.cabex.backend.facture.entity.FactureValidee.builder()
                        .referenceFactureValidee(genererReferenceValidee(valideLe.getYear()))
                        .factureProforma(facture)
                        .demande(facture.getDemande())
                        .montant(montantFinal)
                        .validePar(validateur)
                        .valideLe(valideLe)
                        .build();
        factureValideeRepository.save(validee);

        List<LigneService> lignes = ligneRepository.findByDemandeId(facture.getDemande().getId());
        DemandeService demande = facture.getDemande();

        // Plus de factures enfant de paiement (PRESTATION/DEBOURS) : en mode
        // UNIQUE, la facture validée (générale) est directement liée aux paiements.
        // Les abonnements se règlent via la facture du mois (créée manuellement a
        // partir de la facture validée).

        // Pour chaque ligne EXTERNALISATION de la demande liée à cette facture,
        // passer le statut à EN_COURS (VALIDATION automatique après validation proforma).
        // Toutes les lignes EXTERNALISATION passent EN_COURS, y compris
        // CREATION / TRANSACTION_IMMOBILIERE.
        boolean demandePasseEnCours = false;
        String statutActuel = statutActuelDemande(demande.getId());
        for (LigneService ligne : lignes) {
            if (ligne.getFacture() != null && ligne.getFacture().getId().equals(facture.getId())) {
                if (LigneServiceService.CATEGORIE_EXTERNALISATION.equalsIgnoreCase(
                        ligne.getCategorie())) {
                    ligne.setStatut(LigneServiceService.LIGNE_EN_COURS);
                    ligneRepository.save(ligne);
                    ajouterHistoriqueLigne(ligne, LigneServiceService.LIGNE_EN_COURS,
                            "Facture validée : " + facture.getReferenceFacture()
                                    + " → service mis EN_COURS"
                                    + (commentaire != null && !commentaire.isBlank()
                                            ? " — " + commentaire : ""));
                    if (!LigneServiceService.LIGNE_EN_COURS.equals(statutActuel)) {
                        demandePasseEnCours = true;
                    }
                } else {
                    // DEBOURS figé dans la proforma (si non déjà EN_COURS à la création).
                    if (ligne.getStatut() == null) {
                        ligne.setStatut(LigneServiceService.LIGNE_EN_COURS);
                        ligneRepository.save(ligne);
                    }
                    ajouterHistoriqueLigne(ligne, LigneServiceService.LIGNE_EN_COURS,
                            "Facture validée : " + facture.getReferenceFacture()
                                    + " — ligne débours"
                                    + (commentaire != null && !commentaire.isBlank()
                                            ? " — " + commentaire : ""));
                }
            }
        }

        if (demandePasseEnCours && !LigneServiceService.LIGNE_EN_COURS.equals(statutActuel)) {
            ajouterHistoriqueDemande(demande, LigneServiceService.LIGNE_EN_COURS,
                    "Demande passée EN_COURS après validation de la facture proforma "
                            + facture.getReferenceFacture());
            notificationService.notifierChangementStatut(demande,
                    LigneServiceService.LIGNE_EN_COURS);
            auditService.log(AuditActions.STATUS_CHANGE, "DEMANDE", "DemandeService",
                    Long.valueOf(demande.getId()), statutActuel,
                    LigneServiceService.LIGNE_EN_COURS);
        }
        String statutDemandeCourant = demandePasseEnCours
                && !LigneServiceService.LIGNE_EN_COURS.equals(statutActuel)
                ? LigneServiceService.LIGNE_EN_COURS
                : statutActuel;

        ajouterHistoriqueDemande(demande, statutDemandeCourant,
                "Facture validée : proforma " + facture.getReferenceFacture()
                        + " → validée " + validee.getReferenceFactureValidee()
                        + " (" + montantFinal + ")");

        auditService.log(AuditActions.STATUS_CHANGE, "FACTURE", "Facture",
                Long.valueOf(facture.getId()), FACTURE_PROFORMA, FACTURE_VALIDEE);

        return toResponse(facture);
    }

    public FactureResponse toResponse(Facture facture) {
        List<FactureLigneResponse> lignes = ligneRepository.findByDemandeId(
                        facture.getDemande() != null ? facture.getDemande().getId() : -1).stream()
                .filter(l -> l.getFacture() != null && l.getFacture().getId().equals(facture.getId()))
                .map(l -> new com.cabex.backend.facture.dto.FactureLigneResponse(
                        l.getId(),
                        l.getService() != null ? l.getService().getId() : null,
                        l.getService() != null ? l.getService().getNomService() : null,
                        l.getTarif(),
                        l.getTarifProforma(),
                        l.getDebutService(),
                        l.getFinService(),
                        l.getStatut(),
                        com.cabex.backend.demande.mapper.DemandeMapper.libelleLigne(l),
                        l.getCategorie() != null ? l.getCategorie() : "EXTERNALISATION"))
                .toList();
        List<com.cabex.backend.facture.dto.FactureProformaLigneResponse> lignesProforma =
                facture.getLignesProforma() != null
                        ? facture.getLignesProforma().stream()
                                .sorted(java.util.Comparator.comparing(
                                        com.cabex.backend.facture.entity.FactureProformaLigne::getOrdre,
                                        java.util.Comparator.nullsLast(Integer::compareTo)))
                                .map(l -> new com.cabex.backend.facture.dto.FactureProformaLigneResponse(
                                        l.getOrdre(),
                                        l.getLigneService() != null ? l.getLigneService().getId() : null,
                                        l.getDesignation(),
                                        l.getCategorie(),
                                        l.getTypePrestation(),
                                        l.getPu(),
                                        l.getQuantite(),
                                        l.getMontantHtva(),
                                        l.getRemise(),
                                        l.getNetCommercial()))
                                .toList()
                        : java.util.List.of();
        com.cabex.backend.facture.entity.FactureValidee validee =
                facture.getId() != null
                        ? factureValideeRepository.findByFactureProformaId(facture.getId()).orElse(null)
                        : null;
        return new com.cabex.backend.facture.dto.FactureResponse(
                facture.getId(),
                facture.getReferenceFacture(),
                validee != null ? validee.getReferenceFactureValidee() : null,
                validee != null ? validee.getId() : null,
                facture.getDemande() != null ? facture.getDemande().getId() : null,
                facture.getDemande() != null ? facture.getDemande().getReferenceDemande() : null,
                facture.getModeFacturation(),
                facture.getMontant(),
                validee != null ? validee.getMontant() : null,
                facture.getStatut(),
                validee != null && validee.getValidePar() != null ? validee.getValidePar().getId() : null,
                validee != null && validee.getValidePar() != null
                        ? validee.getValidePar().getPrenom() + " " + validee.getValidePar().getNom()
                        : null,
                validee != null ? validee.getValideLe() : null,
                lignes,
                lignesProforma);
    }

    private Facture creerFacture(DemandeService demande, String mode, BigDecimal montant) {
        return Facture.builder()
                .referenceFacture(genererReferenceProforma(demande))
                .demande(demande)
                .modeFacturation(mode)
                .montant(montant)
                .statut(FACTURE_PROFORMA)
                .build();
    }

    /**
     * Lignes reprises dans la proforma : EXTERNALISATION + les lignes DÉBOURS
     * dont le montant est annoncé à la création — la proforma liste tout ce
     * qui sera facturé, et la facture validée en découlera au moment de la
     * validation. Un débours sans montant annoncé reste en attente de la
     * « validation du montant » : sa facture validée est créée à ce moment-là,
     * sans passer par la proforma.
     */
    private List<LigneService> lignesDansProforma(Integer demandeId) {
        return ligneRepository.findByDemandeIdOrderByIdAsc(demandeId).stream()
                .filter(l -> !LigneServiceService.estDebours(l)
                        || l.getMontantDebours() != null)
                .toList();
    }

    /**
     * Montant ligne pour les calculs de factures : le montant du débours
     * pour une ligne DEBOURS, sinon le tarif. Un débours sans montant connu
     * (montant encore à valider) vaut 0 : il n'est figuré dans aucune proforma.
     */
    private BigDecimal montantLigne(LigneService ligne) {
        if (LigneServiceService.estDebours(ligne)) {
            return ligne.getMontantDebours() != null ? ligne.getMontantDebours() : BigDecimal.ZERO;
        }
        return ligne.getTarif() != null ? ligne.getTarif() : BigDecimal.ZERO;
    }

    private String normaliserMode(String mode) {
        if (mode == null) {
            return MODE_PAR_SERVICE;
        }
        String normalise = mode.trim().toUpperCase(java.util.Locale.ROOT);
        if (!MODE_UNIQUE.equals(normalise) && !MODE_PAR_SERVICE.equals(normalise)) {
            throw new BusinessException("Mode de facturation invalide (UNIQUE ou PAR_SERVICE)");
        }
        return normalise;
    }

    private void exigerEnAttente(DemandeService demande) {
        String statut = historiqueDemandeRepository.findFirstByDemandeIdOrderByIdDesc(
                        demande.getId())
                .map(h -> h.getStatut() != null ? h.getStatut().getStatut() : null)
                .orElse(null);
        if (!DEMANDE_EN_ATTENTE.equals(statut)) {
            throw new BusinessException(
                    "La facturation ne peut être modifiée que quand la demande est EN_ATTENTE");
        }
    }

    /**
     * Référence proforma : PRO-DDMMYYYY-XXXXX.
     * La date est celle de la demande, XXXXX se réinitialise chaque année.
     */
    private String genererReferenceProforma(DemandeService demande) {
        java.time.LocalDate date = demande.getDateDemande() != null
                ? demande.getDateDemande() : java.time.LocalDate.now();
        String dd = String.format("%02d", date.getDayOfMonth());
        String mm = String.format("%02d", date.getMonthValue());
        String aaaa = String.valueOf(date.getYear());
        String prefix = "PRO-" + dd + mm + aaaa + "-";
        long seq = factureRepository.countByAnneeDemande(date.getYear()) + 1;
        String reference;
        do {
            reference = prefix + String.format("%05d", seq);
            seq++;
        } while (factureRepository.existsByReferenceFacture(reference));
        return reference;
    }

    /** Référence validée : XXXXXEXT/TNR/YYYY, XXXXX réinitialisé chaque année. */
    private String genererReferenceValidee(int annee) {
        String suffixe = "EXT/TNR/" + annee;
        long seq = factureValideeRepository.countByReferenceFactureValideeEndingWith(suffixe) + 1;
        String reference;
        do {
            if (seq > 99999) {
                throw new BusinessException("Limite de numéros de facture atteinte pour " + annee);
            }
            reference = String.format("%05d", seq) + suffixe;
            seq++;
        } while (factureValideeRepository.existsByReferenceFactureValidee(reference));
        return reference;
    }

    private void ajouterHistoriqueLigne(LigneService ligne, String statut, String commentaire) {
        historiqueLigneRepository.save(HistoriqueLigneService.builder()
                .ligneService(ligne)
                .statut(statut)
                .commentaire(commentaire)
                .utilisateur(currentUtilisateur())
                .origine("MANUEL")
                .build());
    }

    /** Ajoute une ligne d'historique pour la demande avec le statut indiqué. */
    private void ajouterHistoriqueDemande(DemandeService demande, String statut,
                                          String commentaire) {
        String statutResolu = statut != null ? statut : DEMANDE_EN_ATTENTE;
        StatutDemande statutEntite = statutDemandeRepository.findByStatut(statutResolu)
                .orElseThrow(() -> new BusinessException(ErrorMessages.STATUT_INVALIDE));
        historiqueDemandeRepository.save(HistoriqueDemande.builder()
                .demande(demande)
                .statut(statutEntite)
                .commentaire(commentaire)
                .utilisateur(currentUtilisateur())
                .build());
    }

    private Facture getFacture(Integer id) {
        return factureRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Facture", id)));
    }

    private String statutActuelDemande(Integer demandeId) {
        return historiqueDemandeRepository.findFirstByDemandeIdOrderByIdDesc(demandeId)
                .map(h -> h.getStatut() != null ? h.getStatut().getStatut() : null)
                .orElse(null);
    }

    private DemandeService verifierDemande(Integer demandeId) {
        return demandeRepository.findById(demandeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Demande", demandeId)));
    }

    private Utilisateur currentUtilisateur() {
        try {
            return utilisateurRepository.findById(SecurityUtils.currentUserId()).orElse(null);
        } catch (Exception e) {
            return null;
        }
    }
}
