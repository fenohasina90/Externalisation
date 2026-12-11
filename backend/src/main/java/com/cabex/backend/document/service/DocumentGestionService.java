package com.cabex.backend.document.service;

import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.audit.action.AuditActions;
import com.cabex.backend.audit.service.AuditService;
import com.cabex.backend.document.dto.DocumentResponse;
import com.cabex.backend.document.dto.FichierDocument;
import com.cabex.backend.document.entity.PieceJointe;
import com.cabex.backend.document.mapper.DocumentMapper;
import com.cabex.backend.document.repository.PieceJointeRepository;
import com.cabex.backend.exception.BusinessException;
import com.cabex.backend.exception.ErrorMessages;
import com.cabex.backend.exception.ResourceNotFoundException;
import com.cabex.backend.paiement.entity.Paiement;
import com.cabex.backend.paiement.repository.PaiementRepository;
import com.cabex.backend.security.SecurityUtils;
import com.cabex.backend.utilisateur.entity.Utilisateur;
import com.cabex.backend.utilisateur.repository.UtilisateurRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class DocumentGestionService {

    private final PieceJointeRepository pieceRepository;
    private final DemandeServiceRepository demandeRepository;
    private final PaiementRepository paiementRepository;
    private final UtilisateurRepository utilisateurRepository;
    private final PdfGenerator pdfGenerator;
    private final AuditService auditService;
    private final ConfigurationService configurationService;
    private final com.cabex.backend.facture.repository.FactureRepository factureRepository;
    private final com.cabex.backend.facture.repository.FactureValideeRepository factureValideeRepository;
    private final com.cabex.backend.dossier.repository.DossierCreationRepository dossierRepository;
    private final com.cabex.backend.dossier.repository.DossierTransactionImmobiliereRepository
            dossierTransactionRepository;
    private final com.cabex.backend.client.repository.SocieteRepository societeRepository;
    private final com.cabex.backend.facture.service.FactureService factureService;
    private final com.cabex.backend.service.repository.DomaineServiceRepository domaineServiceRepository;

    @Value("${app.document.storage-path}")
    private String storagePath;

    @Value("${app.document.max-size}")
    private long maxSize;

    public DocumentGestionService(PieceJointeRepository pieceRepository,
                                  DemandeServiceRepository demandeRepository,
                                  PaiementRepository paiementRepository,
                                  UtilisateurRepository utilisateurRepository,
                                  PdfGenerator pdfGenerator,
                                  AuditService auditService,
                                  ConfigurationService configurationService,
                                  com.cabex.backend.facture.repository.FactureRepository factureRepository,
                                  com.cabex.backend.facture.repository.FactureValideeRepository factureValideeRepository,
                                  com.cabex.backend.dossier.repository.DossierCreationRepository dossierRepository,
                                  com.cabex.backend.dossier.repository.DossierTransactionImmobiliereRepository
                                          dossierTransactionRepository,
                                  com.cabex.backend.client.repository.SocieteRepository societeRepository,
                                  com.cabex.backend.facture.service.FactureService factureService,
                                  com.cabex.backend.service.repository.DomaineServiceRepository domaineServiceRepository) {
        this.pieceRepository = pieceRepository;
        this.demandeRepository = demandeRepository;
        this.paiementRepository = paiementRepository;
        this.utilisateurRepository = utilisateurRepository;
        this.pdfGenerator = pdfGenerator;
        this.auditService = auditService;
        this.configurationService = configurationService;
        this.factureRepository = factureRepository;
        this.factureValideeRepository = factureValideeRepository;
        this.dossierRepository = dossierRepository;
        this.dossierTransactionRepository = dossierTransactionRepository;
        this.societeRepository = societeRepository;
        this.factureService = factureService;
        this.domaineServiceRepository = domaineServiceRepository;
    }

    /**
     * Taille maximale effective : valeur d'administration TAILLE_MAX_FICHIER,
     * avec repli sur la propriété {@code app.document.max-size}. Toute
     * modification depuis l'administration s'applique au prochain téléversement.
     */
    private long tailleMaxEffective() {
        return configurationService.lireEntierLong("TAILLE_MAX_FICHIER", maxSize);
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> listByDemande(Integer demandeId) {
        verifierDemande(demandeId);
        return pieceRepository.findByDemandeIdOrderByCreatedAtDesc(demandeId)
                .stream().map(DocumentMapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> listByPaiement(Integer paiementId) {
        verifierPaiement(paiementId);
        return pieceRepository.findByPaiementIdOrderByCreatedAtDesc(paiementId)
                .stream().map(DocumentMapper::toResponse).toList();
    }

    @Transactional
    public DocumentResponse upload(Integer demandeId, MultipartFile fichier, String description) {
        DemandeService demande = verifierDemande(demandeId);
        return enregistrerPiece(demande, null, fichier, description);
    }

    @Transactional
    public DocumentResponse uploadPaiement(Integer paiementId, MultipartFile fichier, String description) {
        Paiement paiement = verifierPaiement(paiementId);
        return enregistrerPiece(paiement.getDemande(), paiement, fichier, description);
    }

    private DocumentResponse enregistrerPiece(DemandeService demande, Paiement paiement,
                                              MultipartFile fichier, String description) {
        if (fichier == null || fichier.isEmpty()) {
            throw new BusinessException("Le fichier est obligatoire");
        }
        if (fichier.getSize() > tailleMaxEffective()) {
            throw new BusinessException("Le fichier dépasse la taille maximale autorisée ("
                    + (tailleMaxEffective() / (1024 * 1024)) + " Mo)");
        }
        String nomOriginal = fichier.getOriginalFilename() == null
                ? "document" : fichier.getOriginalFilename();
        String extension = extensionDe(nomOriginal);
        String nomStockage = UUID.randomUUID() + "." + extension;
        Path dossier = Paths.get(storagePath);
        try {
            Files.createDirectories(dossier);
            Path cible = dossier.resolve(nomStockage);
            Files.copy(fichier.getInputStream(), cible, StandardCopyOption.REPLACE_EXISTING);

            PieceJointe piece = PieceJointe.builder()
                    .demande(demande)
                    .paiement(paiement)
                    .nomFichier(nomStockage)
                    .nomOriginal(nomOriginal)
                    .cheminFichier(cible.toString())
                    .typeFichier(extension)
                    .tailleFichier(fichier.getSize())
                    .description(description)
                    .uploadedBy(currentUtilisateur())
                    .build();
            PieceJointe saved = pieceRepository.save(piece);
            auditService.log(AuditActions.CREATE, "DOCUMENT", "PieceJointe",
                    Long.valueOf(saved.getId()), null, "fichier=" + nomOriginal);
            return DocumentMapper.toResponse(saved);
        } catch (IOException e) {
            throw new BusinessException("Impossible d'enregistrer le fichier : " + e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public FichierDocument telecharger(Integer id) {
        PieceJointe piece = getPiece(id);
        try {
            byte[] contenu = Files.readAllBytes(Paths.get(piece.getCheminFichier()));
            return new FichierDocument(piece.getId(), piece.getNomOriginal(),
                    piece.getTypeFichier(), piece.getCheminFichier(), contenu);
        } catch (IOException e) {
            throw new ResourceNotFoundException(
                    "Fichier introuvable sur le disque pour le document " + id);
        }
    }

    @Transactional
    public void delete(Integer id) {
        PieceJointe piece = getPiece(id);
        String nom = piece.getNomOriginal();
        try {
            Files.deleteIfExists(Paths.get(piece.getCheminFichier()));
        } catch (IOException ignored) {
            // le fichier peut ne plus exister; on supprime quand même l'enregistrement
        }
        pieceRepository.delete(piece);
        auditService.log(AuditActions.DELETE, "DOCUMENT", "PieceJointe",
                Long.valueOf(id), "fichier=" + nom, null);
    }

    @Transactional(readOnly = true)
    public byte[] recapitulatifDemande(Integer demandeId) {
        DemandeService demande = demandeRepository.findById(demandeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Demande", demandeId)));
        // Demandes à fiche dédiée : création, puis transaction immobilière.
        return dossierRepository.findByDemandeId(demandeId)
                .map(dossier -> pdfGenerator.ficheCreation(demande, dossier))
                .or(() -> dossierTransactionRepository.findByDemandeId(demandeId)
                        .map(dossier -> pdfGenerator.ficheTransactionImmobiliere(demande, dossier)))
                .orElseGet(() -> pdfGenerator.recapitulatifDemande(demande,
                        domaineServiceRepository.findAllByOrderByNomDomaineAsc()));
    }

    @Transactional(readOnly = true)
    public byte[] recuPaiement(Integer paiementId) {
        Paiement paiement = paiementRepository.findById(paiementId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Paiement", paiementId)));
        BigDecimal somme = paiement.getFactureValidee() != null
                ? paiementRepository.sommePayeeParFactureValidee(paiement.getFactureValidee().getId())
                : BigDecimal.ZERO;
        return pdfGenerator.recuPaiement(paiement, somme != null ? somme : BigDecimal.ZERO,
                objetRecu(paiement), objetsFacture(paiement), piecesDuPaiement(paiementId));
    }

    /** Objets détaillés de la facture validée liée au paiement (tous les services facturés). */
    private java.util.List<com.cabex.backend.facture.dto.ObjetLigne> objetsFacture(Paiement paiement) {
        return paiement.getFactureValidee() != null
                ? factureService.objetsFactureValidee(paiement.getFactureValidee())
                : java.util.List.of();
    }

    /** Pièces jointes liées au paiement, affichées dans le reçu. */
    private java.util.List<com.cabex.backend.document.entity.PieceJointe> piecesDuPaiement(Integer paiementId) {
        return pieceRepository.findByPaiementIdOrderByCreatedAtDesc(paiementId);
    }

    /** Objet précis de la facture validée liée au paiement (service / débours / facture générale). */
    private com.cabex.backend.facture.dto.ObjetFactureValideeResponse objetRecu(Paiement paiement) {
        return paiement.getFactureValidee() != null
                ? factureService.objetFactureValidee(paiement.getFactureValidee())
                : null;
    }

    /** Export PDF de la facturation complète du client (onglet Facturation, filtre date appliqué). */
    @Transactional(readOnly = true)
    public byte[] facturationClientPdf(Integer societeId, LocalDate dateDebut, LocalDate dateFin,
                                       String ordre, String recherche) {
        com.cabex.backend.client.entity.Societe societe = societeRepository
                .findById(societeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Client", societeId)));
        List<com.cabex.backend.facture.dto.FactureValideeFicheResponse> fiches =
                factureService.listerFacturationParClient(societeId);
        return pdfGenerator.facturationClientPdf(societe, fiches, dateDebut, dateFin, ordre, recherche);
    }

    /** Export Excel de la facturation complète du client (onglet Facturation, filtre appliqué). */
    @Transactional(readOnly = true)
    public byte[] facturationClientExcel(Integer societeId, LocalDate dateDebut, LocalDate dateFin,
                                         String ordre, String recherche) {
        com.cabex.backend.client.entity.Societe societe = societeRepository
                .findById(societeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Client", societeId)));
        List<com.cabex.backend.facture.dto.FactureValideeFicheResponse> fiches =
                factureService.listerFacturationParClient(societeId);
        return pdfGenerator.facturationClientExcel(societe, fiches, dateDebut, dateFin, ordre, recherche);
    }

    /**
     * Situation de facturation à joindre à l'e-mail d'une facture : toutes les
     * factures validées de l'année en cours, plus les factures impayées des
     * années antérieures. Retourne {@code null} s'il n'y a rien à envoyer : le
     * PDF n'est alors pas joint à l'e-mail.
     */
    @Transactional(readOnly = true)
    public byte[] facturationClientPourEnvoiFacture(Integer societeId) {
        com.cabex.backend.client.entity.Societe societe = societeRepository
                .findById(societeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Client", societeId)));
        List<com.cabex.backend.facture.dto.FactureValideeFicheResponse> fiches =
                factureService.listerFacturationParClient(societeId);
        List<com.cabex.backend.facture.dto.FactureValideeFicheResponse> retenues =
                filtrerSituationFacturation(fiches, LocalDate.now());
        if (retenues.isEmpty()) {
            return null;
        }
        return pdfGenerator.facturationClientPdf(societe, retenues, null, null, "desc", null);
    }

    /**
     * Règle de contenu de la situation de facturation envoyée avec une facture :
     * toutes les factures validées de l'année de {@code reference}, plus les
     * factures impayées des années précédentes. Une facture partiellement payée
     * reste « impayée » tant qu'il reste un montant à payer.
     */
    static List<com.cabex.backend.facture.dto.FactureValideeFicheResponse> filtrerSituationFacturation(
            List<com.cabex.backend.facture.dto.FactureValideeFicheResponse> fiches,
            LocalDate reference) {
        if (fiches == null || fiches.isEmpty() || reference == null) {
            return List.of();
        }
        int annee = reference.getYear();
        return fiches.stream()
                .filter(f -> f.dateFactureValidee() != null)
                .filter(f -> f.dateFactureValidee().getYear() == annee
                        || (f.dateFactureValidee().getYear() < annee
                            && f.resteAPayer() != null
                            && f.resteAPayer().signum() > 0))
                .toList();
    }

    public byte[] factureProforma(Integer factureId) {
        com.cabex.backend.facture.entity.Facture facture = factureRepository.findById(factureId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Facture", factureId)));
        return pdfGenerator.factureProforma(facture);
    }

    @Transactional(readOnly = true)
    public byte[] factureAbonnement(Integer factureValideeId) {
        com.cabex.backend.facture.entity.FactureValidee facture = factureValideeRepository
                .findById(factureValideeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Facture validée", factureValideeId)));
        if (facture.getFactureGenerale() == null) {
            throw new BusinessException(
                    "Ce document ne concerne pas une facture d'abonnement mensuel");
        }
        return pdfGenerator.factureAbonnement(facture);
    }

    /**
     * Document complet d'une facture validée : abonnement mensuel (PDF abonnement),
     * débours (PDF simple) ou facture générale (PDF proforma).
     */
    @Transactional(readOnly = true)
    public byte[] factureValideeDocument(Integer factureValideeId) {
        com.cabex.backend.facture.entity.FactureValidee facture = factureValideeRepository
                .findById(factureValideeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Facture validée", factureValideeId)));
        return pdfGenerator.factureValideeDocument(facture);
    }

    @Transactional
    public DocumentResponse sauvegarderRecapitulatif(Integer demandeId) {
        verifierDemande(demandeId);
        DemandeService demande = demandeRepository.findById(demandeId).orElseThrow();
        boolean ficheCreation = dossierRepository.findByDemandeId(demandeId).isPresent();
        boolean ficheTransaction = !ficheCreation
                && dossierTransactionRepository.findByDemandeId(demandeId).isPresent();
        byte[] contenu = recapitulatifDemande(demandeId);
        String prefixe = ficheCreation ? "fiche-creation-"
                : ficheTransaction ? "fiche-transaction-immobiliere-"
                : "recapitulatif-demande-";
        String description = ficheCreation ? "Fiche de création générée automatiquement"
                : ficheTransaction ? "Fiche de transaction immobilière générée automatiquement"
                : "Récapitulatif de demande généré automatiquement";
        return enregistrerFichier(demande, null,
                prefixe + demande.getReferenceDemande() + ".pdf", description, contenu);
    }

    @Transactional
    public DocumentResponse sauvegarderRecu(Integer paiementId) {
        Paiement paiement = verifierPaiement(paiementId);
        BigDecimal somme = paiement.getFactureValidee() != null
                ? paiementRepository.sommePayeeParFactureValidee(paiement.getFactureValidee().getId())
                : null;
        byte[] contenu = pdfGenerator.recuPaiement(paiement,
                somme != null ? somme : BigDecimal.ZERO, objetRecu(paiement),
                objetsFacture(paiement), piecesDuPaiement(paiement.getId()));
        DemandeService demande = paiement.getDemande();
        return enregistrerFichier(demande, paiement,
                "recu-paiement-" + paiement.getReferencePaiement() + ".pdf",
                "Reçu de paiement généré automatiquement", contenu);
    }

    @Transactional
    private DocumentResponse enregistrerFichier(DemandeService demande, Paiement paiement,
                                                String nomFichier, String description, byte[] contenu) {
        String extension = extensionDe(nomFichier);
        String nomStockage = UUID.randomUUID() + "." + extension;
        Path dossier = Paths.get(storagePath);
        try {
            Files.createDirectories(dossier);
            Path cible = dossier.resolve(nomStockage);
            Files.write(cible, contenu);
            PieceJointe piece = PieceJointe.builder()
                    .demande(demande)
                    .paiement(paiement)
                    .nomFichier(nomStockage)
                    .nomOriginal(nomFichier)
                    .cheminFichier(cible.toString())
                    .typeFichier(extension)
                    .tailleFichier((long) contenu.length)
                    .description(description)
                    .uploadedBy(currentUtilisateur())
                    .build();
            PieceJointe saved = pieceRepository.save(piece);
            auditService.log(AuditActions.CREATE, "DOCUMENT", "PieceJointe",
                    Long.valueOf(saved.getId()), null, "fichier=" + nomFichier);
            return DocumentMapper.toResponse(saved);
        } catch (IOException e) {
            throw new BusinessException("Impossible d'enregistrer le document généré : " + e.getMessage());
        }
    }

    private DemandeService verifierDemande(Integer demandeId) {
        return demandeRepository.findById(demandeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Demande", demandeId)));
    }

    private Paiement verifierPaiement(Integer paiementId) {
        return paiementRepository.findById(paiementId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Paiement", paiementId)));
    }

    private PieceJointe getPiece(Integer id) {
        return pieceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Document", id)));
    }

    private Utilisateur currentUtilisateur() {
        try {
            return utilisateurRepository.findById(SecurityUtils.currentUserId()).orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    private String extensionDe(String nomFichier) {
        int i = nomFichier.lastIndexOf('.');
        return i < 0 ? "bin" : nomFichier.substring(i + 1).toLowerCase(Locale.ROOT);
    }
}
