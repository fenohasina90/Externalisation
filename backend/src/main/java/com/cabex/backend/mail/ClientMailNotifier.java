package com.cabex.backend.mail;

import com.cabex.backend.client.entity.ClientResponsable;
import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.client.repository.ClientResponsableRepository;
import com.cabex.backend.contact.entity.ContactPersonnel;
import com.cabex.backend.contact.repository.ContactPersonnelRepository;
import com.cabex.backend.client.repository.SocieteRepository;
import com.cabex.backend.configuration.service.ConfigurationKeys;
import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.document.service.DocumentGestionService;
import com.cabex.backend.exception.BusinessException;
import com.cabex.backend.exception.ErrorMessages;
import com.cabex.backend.exception.ResourceNotFoundException;
import com.cabex.backend.facture.entity.Facture;
import com.cabex.backend.facture.entity.FactureValidee;
import com.cabex.backend.facture.repository.FactureRepository;
import com.cabex.backend.facture.repository.FactureValideeRepository;
import com.cabex.backend.mail.MailService.PieceJointeEmail;
import com.cabex.backend.paiement.entity.Paiement;
import com.cabex.backend.paiement.repository.PaiementRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Envois e-mail manuels au responsable client, déclenchés par les boutons
 * « Envoyer email » de la fiche de demande :
 * <ul>
 *   <li>proformas : fiche récapitulatif + factures proforma du mode PAR_SERVICE,
 *       sauf le débours qui est remplacé par sa facture validée ;</li>
 *   <li>facture validée : uniquement la facture concernée.</li>
 * </ul>
 * La société est destinataire principal et le responsable client est en copie.
 * Si la société n'a pas d'e-mail, le responsable devient destinataire principal.
 * Sans aucune adresse ou en cas d'échec SMTP, une erreur visible est remontée.
 */
@Service
public class ClientMailNotifier {

    private static final Logger log = LoggerFactory.getLogger(ClientMailNotifier.class);

    private final MailService mailService;
    private final DocumentGestionService documentService;
    private final FactureRepository factureRepository;
    private final FactureValideeRepository factureValideeRepository;
    private final DemandeServiceRepository demandeRepository;
    private final PaiementRepository paiementRepository;
    private final SocieteRepository societeRepository;
    private final ClientResponsableRepository responsableRepository;
    private final ContactPersonnelRepository contactPersonnelRepository;
    private final ConfigurationService configurationService;

    public ClientMailNotifier(MailService mailService,
                              DocumentGestionService documentService,
                              FactureRepository factureRepository,
                              FactureValideeRepository factureValideeRepository,
                              DemandeServiceRepository demandeRepository,
                              PaiementRepository paiementRepository,
                              SocieteRepository societeRepository,
                              ClientResponsableRepository responsableRepository,
                              ContactPersonnelRepository contactPersonnelRepository,
                              ConfigurationService configurationService) {
        this.mailService = mailService;
        this.documentService = documentService;
        this.factureRepository = factureRepository;
        this.factureValideeRepository = factureValideeRepository;
        this.demandeRepository = demandeRepository;
        this.paiementRepository = paiementRepository;
        this.societeRepository = societeRepository;
        this.responsableRepository = responsableRepository;
        this.contactPersonnelRepository = contactPersonnelRepository;
        this.configurationService = configurationService;
    }

    /**
     * Écouteur asynchrone : déclenché après la validation de la transaction de
     * paiement, sur le pool {@code mailTaskExecutor}. Le reçu et la facture sont
     * donc générés sur des données déjà commitées.
     */
    @Async("mailTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onPaiementConfirme(PaiementMailEvent event) {
        DemandeService demande = demandeRepository.findById(event.demandeId()).orElse(null);
        if (demande == null) {
            log.warn("E-mail de paiement ignoré : demande {} introuvable", event.demandeId());
            return;
        }
        notifierPaiement(event.paiementId(), event.referencePaiement(),
                event.factureValideeId(), demande);
    }

    /**
     * Envoie la fiche récapitulatif et les factures proforma d'une demande.
     * En mode PAR_SERVICE, la ligne de débours n'est pas envoyée en proforma :
     * c'est sa facture validée qui est jointe. Tout est réuni dans un seul e-mail.
     */
    @Transactional(readOnly = true)
    public void envoyerProformas(Integer factureId) {
        envoyerProformas(factureId, null);
    }

    @Transactional(readOnly = true)
    public void envoyerProformas(Integer factureId, List<Integer> contactPersonnelIds) {
        Facture facture = factureRepository.findById(factureId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Facture", factureId)));
        DemandeService demande = facture.getDemande();
        if (demande == null) {
            throw new BusinessException("La facture n'est rattachée à aucune demande.");
        }
        Destinataires destinataires = destinataires(demande);

        List<PieceJointeEmail> pieces = new ArrayList<>();
        pieces.add(new PieceJointeEmail(
                "recapitulatif-" + MailService.nomFichier(demande.getReferenceDemande()) + ".pdf",
                documentService.recapitulatifDemande(demande.getId())));

        boolean parService = "PAR_SERVICE".equals(facture.getModeFacturation());
        if (parService) {
            for (Facture f : factureRepository.findByDemandeId(demande.getId())) {
                if (estDebours(f)) {
                    continue;
                }
                pieces.add(new PieceJointeEmail(
                        "proforma-" + MailService.nomFichier(f.getReferenceFacture()) + ".pdf",
                        documentService.factureProforma(f.getId())));
            }
            // Le débours est représenté par sa facture validée, pas par sa proforma.
            for (FactureValidee fv : factureValideeRepository
                    .findByDemandeIdOrderByIdAsc(demande.getId())) {
                if (estDebours(fv)) {
                    pieces.add(new PieceJointeEmail(
                            "facture-" + MailService.nomFichier(fv.getReferenceFactureValidee()) + ".pdf",
                            documentService.factureValideeDocument(fv.getId())));
                }
            }
        } else {
            pieces.add(new PieceJointeEmail(
                    "proforma-" + MailService.nomFichier(facture.getReferenceFacture()) + ".pdf",
                    documentService.factureProforma(factureId)));
        }

        String corps = "<p>Bonjour,</p>"
                + "<p>Nous vous prions de trouver en pièces jointes la fiche récapitulative et "
                + (parService ? "les factures proforma" : "la facture proforma")
                + " de votre demande <strong>" + demande.getReferenceDemande() + "</strong>.</p>"
                + "<p>Nous vous remercions de bien vouloir en prendre connaissance et de nous "
                + "transmettre vos éventuelles observations avant validation.</p>"
                + "<p>Nous restons à votre entière disposition pour toute information "
                + "complémentaire et vous remercions pour votre collaboration.</p>"
                + "<p>Cordialement,</p>";
        envoyer(destinataires, contactPersonnelIds,
                nomClient(demande) + " — Facture proforma et récapitulatif – "
                        + demande.getReferenceDemande() + " — CABINET EXCELLENT",
                corps, pieces);
    }

    /**
     * Envoie la facture validée sur laquelle l'utilisateur a cliqué (facture
     * générale ou facture mensuelle d'un abonnement), avec le PDF complet de
     * la facturation du client tel qu'il est consultable dans l'onglet
     * « Facturation » de sa fiche.
     */
    @Transactional(readOnly = true)
    public void envoyerFactureValidee(Integer factureValideeId) {
        envoyerFactureValidee(factureValideeId, null);
    }

    @Transactional(readOnly = true)
    public void envoyerFactureValidee(Integer factureValideeId, List<Integer> contactPersonnelIds) {
        FactureValidee facture = factureValideeRepository.findById(factureValideeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Facture validée", factureValideeId)));
        DemandeService demande = facture.getDemande();
        if (demande == null) {
            throw new BusinessException("La facture validée n'est rattachée à aucune demande.");
        }
        Destinataires destinataires = destinataires(demande);
        String reference = facture.getReferenceFactureValidee();

        List<PieceJointeEmail> pieces = new ArrayList<>();
        pieces.add(new PieceJointeEmail(
                "facture-" + MailService.nomFichier(reference) + ".pdf",
                documentService.factureValideeDocument(factureValideeId)));

        Integer societeId = demande.getSociete() != null ? demande.getSociete().getId() : null;
        byte[] situationFacturation = societeId != null
                ? documentService.facturationClientPourEnvoiFacture(societeId)
                : null;
        boolean facturationJointe = situationFacturation != null;
        if (facturationJointe) {
            pieces.add(new PieceJointeEmail(
                    "facturation-client-" + societeId + ".pdf", situationFacturation));
        }

        boolean abonnement = facture.getMois() != null;
        String objet;
        String corps;
        if (abonnement) {
            String mois = moisEnLettres(facture.getMois());
            objet = nomClient(demande) + " — Facture abonnement – " + mois
                    + " — CABINET EXCELLENT";
            corps = "<p>Bonjour,</p>"
                    + "<p>Nous vous prions de trouver en pièce jointe votre facture "
                    + "d'abonnement mensuel pour le mois de <strong>" + mois
                    + "</strong>, d'un montant de <strong>" + montant(facture.getMontant())
                    + "</strong>.</p>";
        } else {
            objet = nomClient(demande) + " — Facture " + reference + " — CABINET EXCELLENT";
            corps = "<p>Bonjour,</p>"
                    + "<p>Nous vous prions de trouver en pièce jointe votre facture <strong>"
                    + reference + "</strong> d'un montant de <strong>"
                    + montant(facture.getMontant()) + "</strong>.</p>";
        }
        corps += (facturationJointe
                    ? "<p>Pour faciliter le suivi de votre dossier, le point de votre situation "
                      + "de facturation se trouve également en pièce jointe.</p>"
                    : "")
                + "<p>Nous vous remercions de bien vouloir procéder à son règlement dans un "
                + "délai de </strong>5 jours</strong> à compter de la réception de ce message.</p>"
                + "<p>Si votre règlement a déjà été effectué avant la réception de ce courriel, "
                + "nous vous prions de ne pas en tenir compte et nous vous remercions pour "
                + "votre réactivité.</p>"
                + "<p>Nous restons à votre entière disposition pour toute information "
                + "complémentaire et vous remercions pour votre collaboration.</p>"
                + "<p>Cordialement,</p>";
        envoyer(destinataires, contactPersonnelIds, objet, corps, pieces);
    }

    /**
     * Envoi automatique après enregistrement d'un paiement : facture validée liée
     * et reçu de paiement en pièces jointes. Non bloquant : toute erreur est
     * journalisée, le paiement est déjà enregistré.
     */
    public void notifierPaiement(Integer paiementId, String referencePaiement,
                                 Integer factureValideeId, DemandeService demande) {
        try {
            envoyerPaiement(paiementId, referencePaiement, factureValideeId, demande,
                    false, contactsCopieAutomatique());
        } catch (RuntimeException e) {
            log.error("Échec de l'e-mail de paiement {} (paiement {})",
                    referencePaiement, paiementId, e);
        }
    }

    /**
     * Contacts du personnel configurés dans l'administration pour être copiés sur
     * l'e-mail automatique de paiement. Seule cette configuration décide des
     * copies automatiques : un contact choisi lors d'un envoi manuel n'y change rien.
     */
    private List<Integer> contactsCopieAutomatique() {
        List<Integer> ids = configurationService.lireListeEntiers(
                ConfigurationKeys.COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS);
        return ids == null ? List.of() : ids;
    }

    /** Envoi manuel depuis l'historique des paiements : les erreurs sont visibles. */
    @Transactional(readOnly = true)
    public void envoyerPaiement(Integer paiementId, String referencePaiement,
                                Integer factureValideeId, DemandeService demande) {
        envoyerPaiement(paiementId, referencePaiement, factureValideeId, demande, true, null);
    }

    /** Envoi manuel avec copie optionnelle au personnel du cabinet. */
    @Transactional(readOnly = true)
    public void envoyerPaiement(Integer paiementId, String referencePaiement,
                                Integer factureValideeId, DemandeService demande,
                                List<Integer> contactPersonnelIds) {
        envoyerPaiement(paiementId, referencePaiement, factureValideeId, demande,
                true, contactPersonnelIds);
    }

    private void envoyerPaiement(Integer paiementId, String referencePaiement,
                                 Integer factureValideeId, DemandeService demande,
                                 boolean erreurVisible) {
        envoyerPaiement(paiementId, referencePaiement, factureValideeId, demande,
                erreurVisible, null);
    }

    private void envoyerPaiement(Integer paiementId, String referencePaiement,
                                 Integer factureValideeId, DemandeService demande,
                                 boolean erreurVisible, List<Integer> contactPersonnelIds) {
        Destinataires destinataires = destinataires(demande);
        List<PieceJointeEmail> pieces = List.of(
                new PieceJointeEmail(
                        "facture-" + MailService.nomFichier(String.valueOf(factureValideeId)) + ".pdf",
                        documentService.factureValideeDocument(factureValideeId)),
                new PieceJointeEmail(
                        "recu-" + MailService.nomFichier(referencePaiement) + ".pdf",
                        documentService.recuPaiement(paiementId)));
        String montant = montantRecu(paiementId);
        String corps = "<p>Bonjour,</p>"
                + "<p>Votre paiement <strong>" + referencePaiement
                + "</strong> a bien été enregistré.</p>"
                + "<p><strong>Montant reçu : " + montant + "</strong></p>"
                + "<p>Vous trouverez en pièces jointes la facture concernée et le reçu de paiement.</p>"
                + "<p>Nous restons à votre entière disposition pour toute information complémentaire et vous remercions pour votre collaboration.</p>"
                + "<br/>"
                + "<p>Cordialement,</p>";
        boolean envoye = mailService.envoyerDocumentsClient(
                destinataires.principal(),
                copies(destinataires.copies(), contactPersonnelIds),
                demande.getSociete().getNomSociete() + " — Paiement " + referencePaiement + " — CABINET EXCELLENT", corps, pieces);
        if (!envoye) {
            if (erreurVisible) {
                verifierEnvoi(false);
            } else {
                log.warn("E-mail de paiement non envoyé à {} pour {}",
                        destinataires.principal(), referencePaiement);
            }
        }
    }

    private String montantRecu(Integer paiementId) {
        Paiement paiement = paiementRepository.findById(paiementId).orElse(null);
        if (paiement == null || paiement.getMontantPaye() == null) {
            return "non précisé";
        }
        return String.format(Locale.FRANCE, "%,.0f Ar", paiement.getMontantPaye());
    }

    /** Montant en ariary sans décimales : « 1 250 000 Ar ». */
    private static String montant(BigDecimal valeur) {
        if (valeur == null) {
            return "0 Ar";
        }
        return String.format(Locale.FRANCE, "%,.0f Ar", valeur);
    }

    /** « Décembre 2026 » à partir du premier jour du mois facturé. */
    private static String moisEnLettres(LocalDate mois) {
        if (mois == null) {
            return "";
        }
        String libelle = mois.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRANCE));
        return libelle.substring(0, 1).toUpperCase(Locale.FRANCE) + libelle.substring(1);
    }

    /** Nom du client pour l'objet : société, sinon responsable, sinon « Client ». */
    private String nomClient(DemandeService demande) {
        if (demande.getSociete() != null && demande.getSociete().getNomSociete() != null
                && !demande.getSociete().getNomSociete().isBlank()) {
            return demande.getSociete().getNomSociete().trim();
        }
        if (demande.getClientResponsable() != null
                && demande.getClientResponsable().getNomClient() != null
                && !demande.getClientResponsable().getNomClient().isBlank()) {
            return demande.getClientResponsable().getNomClient().trim();
        }
        return "Client";
    }

    /**
     * Envoie le PDF de facturation d'un client avec les mêmes filtres que
     * l'export PDF de l'onglet « Facturation ». Les filtres appliqués sont
     * rappelés dans le corps du message.
     */
    @Transactional(readOnly = true)
    public void envoyerFacturationClient(Integer societeId, LocalDate dateDebut, LocalDate dateFin,
                                         String ordre, String recherche) {
        envoyerFacturationClient(societeId, dateDebut, dateFin, ordre, recherche, null);
    }

    @Transactional(readOnly = true)
    public void envoyerFacturationClient(Integer societeId, LocalDate dateDebut, LocalDate dateFin,
                                         String ordre, String recherche, List<Integer> contactPersonnelIds) {
        Destinataires destinataires = destinatairesSociete(societeId);
        byte[] pdf = documentService.facturationClientPdf(
                societeId, dateDebut, dateFin, ordre, recherche);
        String corps = "<p>Bonjour,</p>"
                + "<p>Nous vous prions de trouver en pièce jointe votre situation de "
                + "facturation établie par CABEX.</p>"
                + "<p><strong>Paramètres de l'export :</strong><br/>" + filtresFacturation(
                        dateDebut, dateFin, ordre, recherche) + "</p>"
                + "<p>Pour toute question relative à une facture ou à un règlement, nous "
                + "restons à votre entière disposition.</p>"
                + "<p>Nous vous remercions pour votre collaboration.</p>"
                + "<p>Cordialement,</p>";
        String nomSociete = societeRepository.findById(societeId)
                .map(Societe::getNomSociete)
                .orElse("Client");
        envoyer(destinataires, contactPersonnelIds,
                nomSociete + " — Situation de facturation — CABINET EXCELLENT",
                corps,
                List.of(new PieceJointeEmail(
                        "facturation-client-" + societeId + ".pdf", pdf)));
    }

    private String filtresFacturation(LocalDate dateDebut, LocalDate dateFin,
                                      String ordre, String recherche) {
        List<String> lignes = new ArrayList<>();
        DateTimeFormatter format = DateTimeFormatter.ofPattern("dd/MM/yyyy");
        if (dateDebut != null || dateFin != null) {
            String debut = dateDebut != null ? dateDebut.format(format) : "début";
            String fin = dateFin != null ? dateFin.format(format) : "aujourd'hui";
            lignes.add("Période : du " + debut + " au " + fin);
        } else {
            lignes.add("Période : toutes les dates");
        }
        if (recherche != null && !recherche.isBlank()) {
            lignes.add("Recherche : « " + recherche.trim() + " »");
        }
        lignes.add("Tri : " + ("asc".equalsIgnoreCase(ordre)
                ? "du plus ancien au plus récent"
                : "du plus récent au plus ancien"));
        if (dateDebut == null && dateFin == null && (recherche == null || recherche.isBlank())) {
            lignes.add("Aucun autre filtre : toutes les factures sont incluses.");
        }
        return String.join("<br/>", lignes);
    }

    /**
     * Société en destinataire principal, tous les responsables actifs ayant une
     * adresse en copie. Si la société n'a pas d'adresse, le premier responsable
     * devient destinataire principal et les autres restent en copie.
     */
    private Destinataires destinatairesSociete(Integer societeId) {
        Societe societe = societeRepository.findById(societeId).orElse(null);
        String emailSociete = societe != null ? emailPropre(societe.getEmail()) : null;
        List<String> emailsResponsables = new ArrayList<>();
        for (ClientResponsable responsable
                : responsableRepository.findBySocieteIdAndActifTrue(societeId)) {
            ajouterEmail(emailsResponsables, responsable.getEmail());
        }
        return repartirDestinataires(emailSociete, emailsResponsables,
                "Ni la société ni un responsable actif n'a d'adresse e-mail. "
                        + "Renseignez une adresse avant l'envoi.");
    }

    /**
     * Société en destinataire principal, tous les responsables du client en
     * copie. Si la société n'a pas d'adresse, le premier responsable devient
     * destinataire principal et les autres restent en copie.
     */
    private Destinataires destinataires(DemandeService demande) {
        Societe societe = demande.getSociete();
        String emailSociete = societe != null ? emailPropre(societe.getEmail()) : null;

        List<String> emailsResponsables = new ArrayList<>();
        ClientResponsable responsableDemande = demande.getClientResponsable();
        if (responsableDemande != null) {
            ajouterEmail(emailsResponsables, responsableDemande.getEmail());
        }
        if (societe != null) {
            for (ClientResponsable responsable :
                    responsableRepository.findBySocieteIdAndActifTrue(societe.getId())) {
                ajouterEmail(emailsResponsables, responsable.getEmail());
            }
        }

        return destinataires(emailSociete, emailsResponsables);
    }

    private Destinataires destinataires(String emailSociete, List<String> emailsResponsables) {
        return repartirDestinataires(emailSociete, emailsResponsables,
                "Ni la société ni le responsable client n'a d'adresse e-mail. "
                        + "Renseignez une adresse sur la fiche client avant l'envoi.");
    }

    /** Société principale ; à défaut, premier responsable principal et les autres en copie. */
    private Destinataires repartirDestinataires(String emailSociete,
                                                List<String> emailsResponsables,
                                                String messageErreur) {
        if (emailSociete != null) {
            return new Destinataires(emailSociete, List.copyOf(emailsResponsables));
        }
        if (!emailsResponsables.isEmpty()) {
            return new Destinataires(emailsResponsables.get(0),
                    List.copyOf(emailsResponsables.subList(1, emailsResponsables.size())));
        }
        throw new BusinessException(messageErreur);
    }

    private static String emailPropre(String email) {
        return email != null && !email.isBlank() ? email.trim() : null;
    }

    private static void ajouterEmail(List<String> emails, String email) {
        String propre = emailPropre(email);
        if (propre == null) {
            return;
        }
        if (emails.stream().noneMatch(existant -> existant.equalsIgnoreCase(propre))) {
            emails.add(propre);
        }
    }

    /** Envoi avec copie optionnelle au personnel du cabinet (contact actif). */
    private void envoyer(Destinataires destinataires, List<Integer> contactPersonnelIds,
                         String objet, String corps, List<PieceJointeEmail> pieces) {
        verifierEnvoi(mailService.envoyerDocumentsClient(
                destinataires.principal(),
                copies(destinataires.copies(), contactPersonnelIds),
                objet, corps, pieces));
    }

    /** Copies : responsables du client puis contacts du personnel (dédupliqués). */
    private List<String> copies(List<String> copiesResponsables, List<Integer> contactPersonnelIds) {
        List<String> copies = new ArrayList<>();
        if (copiesResponsables != null) {
            for (String email : copiesResponsables) {
                ajouterEmail(copies, email);
            }
        }
        if (contactPersonnelRepository != null && contactPersonnelIds != null) {
            for (Integer id : contactPersonnelIds) {
                if (id == null) continue;
                contactPersonnelRepository.findByIdAndActifTrue(id).ifPresent(contact ->
                        ajouterEmail(copies, contact.getEmail()));
            }
        }
        return copies;
    }

    private record Destinataires(String principal, List<String> copies) {
    }

    private boolean estDebours(Facture facture) {
        if (facture.getLignesProforma() != null && facture.getLignesProforma().stream()
                .anyMatch(l -> "DEBOURS".equalsIgnoreCase(l.getCategorie()))) {
            return true;
        }
        return facture.getLignes() != null && facture.getLignes().stream()
                .anyMatch(l -> "DEBOURS".equalsIgnoreCase(l.getCategorie()));
    }

    private boolean estDebours(FactureValidee facture) {
        return facture.getMois() == null && facture.getFactureProforma() == null;
    }

    private void verifierEnvoi(boolean envoye) {
        if (!envoye) {
            throw new BusinessException(
                    "L'e-mail n'a pas pu être envoyé. Vérifiez la configuration SMTP "
                            + "(identifiants Gmail) et réessayez.");
        }
    }
}
