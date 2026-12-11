package com.cabex.backend.contact.controller;

import com.cabex.backend.contact.dto.ContactPersonnelResponse;
import com.cabex.backend.contact.dto.CreateContactPersonnelRequest;
import com.cabex.backend.contact.dto.UpdateContactPersonnelRequest;
import com.cabex.backend.contact.service.ContactPersonnelService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/contacts-personnel")
@Tag(name = "Contacts du personnel", description = "Référentiel des contacts du cabinet, utilisables en copie des e-mails")
@SecurityRequirement(name = "bearerAuth")
public class ContactPersonnelController {

    private final ContactPersonnelService service;

    public ContactPersonnelController(ContactPersonnelService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('CONTACT_PERSONNEL_VIEW')")
    @Operation(summary = "Lister les contacts du personnel")
    public ResponseEntity<Page<ContactPersonnelResponse>> getAll(
            @RequestParam(required = false) Boolean actif,
            @RequestParam(required = false) String recherche,
            Pageable pageable) {
        return ResponseEntity.ok(service.getAll(actif, recherche, pageable));
    }

    @GetMapping("/actifs")
    @PreAuthorize("hasAuthority('CONTACT_PERSONNEL_VIEW')")
    @Operation(summary = "Lister les contacts actifs (sélection des copies d'e-mail)")
    public ResponseEntity<List<ContactPersonnelResponse>> getActifs() {
        return ResponseEntity.ok(service.getActifs());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('CONTACT_PERSONNEL_VIEW')")
    public ResponseEntity<ContactPersonnelResponse> getById(@PathVariable Integer id) {
        return ResponseEntity.ok(service.getById(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('CONTACT_PERSONNEL_MANAGE')")
    @Operation(summary = "Créer un contact du personnel (administration)")
    public ResponseEntity<ContactPersonnelResponse> create(
            @Valid @RequestBody CreateContactPersonnelRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('CONTACT_PERSONNEL_MANAGE')")
    public ResponseEntity<ContactPersonnelResponse> update(
            @PathVariable Integer id, @Valid @RequestBody UpdateContactPersonnelRequest request) {
        return ResponseEntity.ok(service.update(id, request));
    }

    @PatchMapping("/{id}/activation")
    @PreAuthorize("hasAuthority('CONTACT_PERSONNEL_MANAGE')")
    public ResponseEntity<ContactPersonnelResponse> setActif(
            @PathVariable Integer id, @RequestBody Map<String, Boolean> body) {
        Boolean actif = body != null ? body.get("actif") : null;
        return ResponseEntity.ok(service.setActif(id, Boolean.TRUE.equals(actif)));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('CONTACT_PERSONNEL_MANAGE')")
    public ResponseEntity<Void> delete(@PathVariable Integer id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
