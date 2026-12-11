package com.cabex.backend.document.controller;

import com.cabex.backend.document.dto.DocumentResponse;
import com.cabex.backend.document.dto.FichierDocument;
import com.cabex.backend.document.service.DocumentGestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@Tag(name = "Documents", description = "Pièces jointes et génération de documents PDF")
@SecurityRequirement(name = "bearerAuth")
public class DocumentController {

    private final DocumentGestionService documentService;
    private final com.cabex.backend.facture.repository.FactureValideeRepository factureValideeRepository;
    private final com.cabex.backend.mail.ClientMailNotifier clientMailNotifier;

    public DocumentController(DocumentGestionService documentService,
                              com.cabex.backend.facture.repository.FactureValideeRepository factureValideeRepository,
                              com.cabex.backend.mail.ClientMailNotifier clientMailNotifier) {
        this.documentService = documentService;
        this.factureValideeRepository = factureValideeRepository;
        this.clientMailNotifier = clientMailNotifier;
    }

    @GetMapping("/demandes/{id}/documents")
    @PreAuthorize("hasAuthority('DOCUMENT_DEMANDE_VIEW')")
    @Operation(summary = "Lister les documents d'une demande")
    public ResponseEntity<List<DocumentResponse>> listByDemande(@PathVariable Integer id) {
        return ResponseEntity.ok(documentService.listByDemande(id));
    }

    @PostMapping(value = "/demandes/{id}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('DOCUMENT_DEMANDE_UPLOAD')")
    @Operation(summary = "Uploader un document pour une demande",
            description = "Tous types de fichiers acceptés (pdf, images, doc(x), xls(x), "
                    + "txt, archives…). Taille max : 10 Mo par défaut.")
    public ResponseEntity<DocumentResponse> upload(@PathVariable Integer id,
                                                   @RequestPart("fichier") MultipartFile fichier,
                                                   @RequestParam(required = false) String description) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(documentService.upload(id, fichier, description));
    }

    @GetMapping("/paiements/{id}/documents")
    @PreAuthorize("hasAuthority('DOCUMENT_PAIEMENT_VIEW')")
    @Operation(summary = "Lister les documents d'un paiement")
    public ResponseEntity<List<DocumentResponse>> listByPaiement(@PathVariable Integer id) {
        return ResponseEntity.ok(documentService.listByPaiement(id));
    }

    @PostMapping(value = "/paiements/{id}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('PAIEMENT_CREATE')")
    @Operation(summary = "Uploader une pièce jointe pour un paiement",
            description = "Justificatif de règlement ; tous types de fichiers acceptés.")
    public ResponseEntity<DocumentResponse> uploadPaiement(@PathVariable Integer id,
                                                           @RequestPart("fichier") MultipartFile fichier,
                                                           @RequestParam(required = false) String description) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(documentService.uploadPaiement(id, fichier, description));
    }

    @GetMapping("/documents/{id}/download")
    @PreAuthorize("hasAnyAuthority('DOCUMENT_DEMANDE_VIEW', 'DOCUMENT_PAIEMENT_VIEW')")
    @Operation(summary = "Télécharger un document")
    public ResponseEntity<byte[]> download(@PathVariable Integer id) {
        FichierDocument f = documentService.telecharger(id);
        String contentDisposition = "attachment; filename*=UTF-8''"
                + URLEncoder.encode(f.nomOriginal(), StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(f.contenu());
    }

    @DeleteMapping("/documents/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_DEMANDE_DELETE')")
    @Operation(summary = "Supprimer un document (réservé SUPER_ADMIN)",
            description = "Supprime le fichier disque et l'enregistrement")
    public ResponseEntity<Void> delete(@PathVariable Integer id) {
        documentService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/demandes/{id}/documents/recapitulatif")
    @PreAuthorize("hasAuthority('DOCUMENT_DEMANDE_VIEW')")
    @Operation(summary = "Générer le récapitulatif de demande (PDF)",
            description = "Par défaut envoie le PDF en téléchargement. Avec sauvegarder=true, l'enregistre comme document.")
    public ResponseEntity<?> recapitulatif(@PathVariable Integer id,
                                           @RequestParam(defaultValue = "false") boolean sauvegarder) {
        if (sauvegarder) {
            return ResponseEntity.ok(Map.of("document", documentService.sauvegarderRecapitulatif(id)));
        }
        return pdfResponse(documentService.recapitulatifDemande(id), "recapitulatif-demande-" + id + ".pdf");
    }

    @GetMapping("/paiements/{id}/document/recepisse")
    @PreAuthorize("hasAuthority('DOCUMENT_PAIEMENT_VIEW')")
    @Operation(summary = "Générer le reçu de paiement (PDF) — SUPER_ADMIN + ECONOMAT",
            description = "Par défaut envoie le PDF en téléchargement. Avec sauvegarder=true, l'enregistre comme document.")
    public ResponseEntity<?> recuPaiement(@PathVariable Integer id,
                                          @RequestParam(defaultValue = "false") boolean sauvegarder) {
        if (sauvegarder) {
            return ResponseEntity.ok(Map.of("document", documentService.sauvegarderRecu(id)));
        }
        return pdfResponse(documentService.recuPaiement(id), "recu-paiement-" + id + ".pdf");
    }


    @GetMapping("/factures/{id}/document/proforma")
    @PreAuthorize("hasAuthority('FACTURE_VIEW')")
    @Operation(summary = "Générer la facture proforma (PDF)")
    public ResponseEntity<byte[]> factureProforma(@PathVariable Integer id) {
        return pdfResponse(documentService.factureProforma(id), "facture-proforma-" + id + ".pdf");
    }

    @GetMapping("/factures-validees/{id}/document/abonnement")
    @PreAuthorize("hasAuthority('FACTURE_VIEW')")
    @Operation(summary = "Générer la facture mensuelle d'abonnement (PDF)",
            description = "Références affichées : facture générale validée, facture proforma et demande")
    public ResponseEntity<byte[]> factureAbonnement(@PathVariable Integer id) {
        return pdfResponse(documentService.factureAbonnement(id), "facture-abonnement-" + id + ".pdf");
    }

    @GetMapping("/clients/{id}/factures/document")
    @PreAuthorize("hasAuthority('FACTURE_VIEW')")
    @Operation(summary = "Exporter la facturation d'un client (PDF)",
            description = "Même contenu que l'onglet « Facturation » de la fiche client, exporté "
                    + "pour les dates de la facture générale sélectionnées (début/fin et ordre).")
    public ResponseEntity<byte[]> facturationClientPdf(
            @PathVariable Integer id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin,
            @RequestParam(required = false, defaultValue = "desc") String ordre,
            @RequestParam(required = false) String recherche) {
        return pdfResponse(documentService.facturationClientPdf(id, dateDebut, dateFin, ordre, recherche),
                "facturation-client-" + id + ".pdf");
    }

    @PostMapping("/clients/{id}/factures/envoyer-email")
    @PreAuthorize("hasAuthority('FACTURE_VIEW')")
    @Operation(summary = "Envoyer le PDF de facturation d'un client par e-mail",
            description = "Applique les mêmes filtres que l'export PDF et les rappelle dans le message")
    public ResponseEntity<java.util.Map<String, String>> envoyerFacturationClient(
            @PathVariable Integer id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin,
            @RequestParam(required = false, defaultValue = "desc") String ordre,
            @RequestParam(required = false) String recherche,
            @RequestParam(required = false) java.util.List<Integer> contactPersonnelIds) {
        clientMailNotifier.envoyerFacturationClient(
                id, dateDebut, dateFin, ordre, recherche, contactPersonnelIds);
        return ResponseEntity.ok(java.util.Map.of(
                "message", "PDF de facturation envoyé par e-mail au client."));
    }

    @GetMapping("/clients/{id}/factures/excel")
    @PreAuthorize("hasAuthority('FACTURE_VIEW')")
    @Operation(summary = "Exporter la facturation d'un client (Excel)",
            description = "Même contenu que l'onglet « Facturation » de la fiche client, exporté "
                    + "en classeur Excel .xlsx avec le filtre appliqué.")
    public ResponseEntity<byte[]> facturationClientExcel(
            @PathVariable Integer id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin,
            @RequestParam(required = false, defaultValue = "desc") String ordre,
            @RequestParam(required = false) String recherche) {
        return excelResponse(documentService.facturationClientExcel(id, dateDebut, dateFin, ordre, recherche),
                "facturation-client-" + id + ".xlsx");
    }

    @GetMapping("/factures-validees/{id}/document")
    @PreAuthorize("hasAuthority('FACTURE_VIEW')")
    @Operation(summary = "Télécharger la facture validée (PDF)",
            description = "Document complet selon le type : facture du mois (abonnement), facture de débours, ou facture validée issue d'une proforma")
    public ResponseEntity<byte[]> factureDocument(@PathVariable Integer id) {
        String nomFichier = "facture-" + id + ".pdf";
        try {
            com.cabex.backend.facture.entity.FactureValidee fv = factureValideeRepository.findById(id).orElse(null);
            if (fv != null && fv.getReferenceFactureValidee() != null) {
                nomFichier = fv.getReferenceFactureValidee().replace('/', '-') + ".pdf";
            }
        } catch (Exception ignored) {
            // nom générique
        }
        return pdfResponse(documentService.factureValideeDocument(id), nomFichier);
    }

    private ResponseEntity<byte[]> excelResponse(byte[] contenu, String nomFichier) {
        String contentDisposition = "inline; filename*=UTF-8''"
                + URLEncoder.encode(nomFichier, StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE,
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition)
                .body(contenu);
    }

    private ResponseEntity<byte[]> pdfResponse(byte[] contenu, String nomFichier) {
        String contentDisposition = "inline; filename*=UTF-8''"
                + URLEncoder.encode(nomFichier, StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition)
                .contentType(MediaType.APPLICATION_PDF)
                .body(contenu);
    }
}
