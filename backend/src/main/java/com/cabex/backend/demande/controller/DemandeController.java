package com.cabex.backend.demande.controller;

import com.cabex.backend.demande.dto.ChangeStatutRequest;
import com.cabex.backend.demande.dto.CreateDemandeRequest;
import com.cabex.backend.demande.dto.DemandeResponse;
import com.cabex.backend.demande.dto.HistoriqueDemandeResponse;
import com.cabex.backend.demande.dto.SituationFinanciereResponse;
import com.cabex.backend.demande.dto.StatutResponse;
import com.cabex.backend.demande.dto.UpdateDemandeRequest;
import com.cabex.backend.demande.service.DemandeGestionService;
import com.cabex.backend.demande.service.SituationFinanciereService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/demandes")
@Tag(name = "Demandes", description = "Gestion des demandes de service")
@SecurityRequirement(name = "bearerAuth")
public class DemandeController {

    private final DemandeGestionService demandeService;
    private final SituationFinanciereService situationFinanciereService;

    public DemandeController(DemandeGestionService demandeService,
                             SituationFinanciereService situationFinanciereService) {
        this.demandeService = demandeService;
        this.situationFinanciereService = situationFinanciereService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('DEMANDE_VIEW')")
    @Operation(summary = "Lister / rechercher / filtrer les demandes",
            description = "Pagination, recherche par référence, filtres société/service/commercial/statut, dates de demande (dateDebut/dateFin sur date_demande), dates de paiement (datePaiementDebut/datePaiementFin sur paiement.date_paiement, au moins un paiement actif dans la période), actif, situation, catégorie et type de prestation")
    public ResponseEntity<Page<DemandeResponse>> getAll(
            @RequestParam(required = false) String recherche,
            @RequestParam(required = false) Integer societeId,
            @RequestParam(required = false) Integer serviceId,
            @RequestParam(required = false) Integer commercialId,
            @RequestParam(required = false) String statut,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate datePaiementDebut,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate datePaiementFin,
            @RequestParam(required = false) Boolean actif,
            @RequestParam(required = false) String situation,
            @RequestParam(required = false) String categorie,
            @RequestParam(required = false) String typePrestation,
            Pageable pageable) {
        return ResponseEntity.ok(demandeService.getAll(recherche, societeId, serviceId,
                commercialId, statut, dateDebut, dateFin,
                datePaiementDebut, datePaiementFin,
                actif, situation, normaliser(categorie), normaliser(typePrestation), pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('DEMANDE_VIEW')")
    @Operation(summary = "Consulter le détail d'une demande",
            description = "Informations client, service, dates, tarif, statut, montant payé / restant")
    public ResponseEntity<DemandeResponse> getById(@PathVariable Integer id) {
        return ResponseEntity.ok(demandeService.getById(id));
    }

    @GetMapping("/{id}/situation-financiere")
    @PreAuthorize("hasAuthority('DEMANDE_VIEW')")
    @Operation(summary = "Situation financière d'une demande service par service",
            description = "Montants calculés à partir des factures validées liées à chaque service ; "
                    + "la situation globale suit les services encore en cours, avec priorité au retard")
    public ResponseEntity<SituationFinanciereResponse> situationFinanciere(@PathVariable Integer id) {
        return ResponseEntity.ok(situationFinanciereService.calculer(id));
    }

    @GetMapping("/reference/{reference}")
    @PreAuthorize("hasAuthority('DEMANDE_VIEW')")
    @Operation(summary = "Consulter le détail d'une demande par sa référence (ex. DEM-12112026EXT00009)")
    public ResponseEntity<DemandeResponse> getByReference(@PathVariable String reference) {
        return ResponseEntity.ok(demandeService.getByReference(reference));
    }

    @GetMapping("/{id}/historique")
    @PreAuthorize("hasAuthority('DEMANDE_VIEW')")
    @Operation(summary = "Consulter l'historique / timeline d'une demande",
            description = "Chaque changement de statut enregistre utilisateur, ancien/nouveau statut, commentaire et date")
    public ResponseEntity<List<HistoriqueDemandeResponse>> getHistorique(@PathVariable Integer id) {
        return ResponseEntity.ok(demandeService.getHistorique(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('DEMANDE_CREATE')")
    @Operation(summary = "Créer une demande de service",
            description = "Génère une référence unique DEM-DDMMYYYYEXTXXXXX et crée l'historique initial (EN_ATTENTE)")
    public ResponseEntity<DemandeResponse> create(@Valid @RequestBody CreateDemandeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(demandeService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('DEMANDE_UPDATE')")
    @Operation(summary = "Modifier une demande", description = "Autorisé tant que la demande est EN_ATTENTE et qu'aucune proforma n'est validée : responsable client, commercial, date, commentaire et mode de facturation (avec régénération des proformas). Les services se modifient via les endpoints dédiés.")
    public ResponseEntity<DemandeResponse> update(@PathVariable Integer id,
                                                  @Valid @RequestBody UpdateDemandeRequest request) {
        return ResponseEntity.ok(demandeService.update(id, request));
    }

    @PatchMapping("/{id}/statut")
    @PreAuthorize("hasAuthority('DEMANDE_STATUS_UPDATE')")
    @Operation(summary = "Changer le statut d'une demande",
            description = "EN_ATTENTE → VALIDATION (contrôlée : factures validées + plans établis) → EN_COURS ; EN_COURS → TERMINEE (manuelle ou automatique) ; ANNULEE depuis EN_ATTENTE uniquement ; chaque changement est historié")
    public ResponseEntity<DemandeResponse> changeStatut(@PathVariable Integer id,
                                                        @Valid @RequestBody ChangeStatutRequest request) {
        return ResponseEntity.ok(demandeService.changeStatut(id, request));
    }

    @PatchMapping("/{id}/archive")
    @PreAuthorize("hasAuthority('DEMANDE_UPDATE')")
    @Operation(summary = "Archiver / désarchiver une demande")
    public ResponseEntity<DemandeResponse> archive(@PathVariable Integer id,
                                                   @RequestBody Map<String, Boolean> body) {
        boolean archive = Boolean.TRUE.equals(body.get("archive"));
        return ResponseEntity.ok(demandeService.archive(id, archive));
    }

    @GetMapping("/statuts")
    @PreAuthorize("hasAuthority('DEMANDE_VIEW')")
    @Operation(summary = "Lister les statuts possibles d'une demande")
    public ResponseEntity<List<StatutResponse>> getStatuts() {
        return ResponseEntity.ok(demandeService.getStatuts());
    }

    /** Normalise les filtres texte : trim + majuscules. */
    private static String normaliser(String valeur) {
        if (valeur == null) {
            return null;
        }
        String trim = valeur.trim();
        return trim.isEmpty() ? null : trim.toUpperCase(java.util.Locale.ROOT);
    }
}
