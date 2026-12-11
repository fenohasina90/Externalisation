package com.cabex.backend.contact.service;

import com.cabex.backend.audit.action.AuditActions;
import com.cabex.backend.audit.service.AuditService;
import com.cabex.backend.contact.dto.ContactPersonnelResponse;
import com.cabex.backend.contact.dto.CreateContactPersonnelRequest;
import com.cabex.backend.contact.dto.UpdateContactPersonnelRequest;
import com.cabex.backend.contact.entity.ContactPersonnel;
import com.cabex.backend.contact.mapper.ContactPersonnelMapper;
import com.cabex.backend.contact.repository.ContactPersonnelRepository;
import com.cabex.backend.exception.DuplicateResourceException;
import com.cabex.backend.exception.ErrorMessages;
import com.cabex.backend.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/** Gestion des contacts du personnel du cabinet (référentiel d'administration). */
@Service
public class ContactPersonnelService {

    private final ContactPersonnelRepository repository;
    private final AuditService auditService;

    public ContactPersonnelService(ContactPersonnelRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public Page<ContactPersonnelResponse> getAll(Boolean actif, String recherche, Pageable pageable) {
        String terme = recherche != null && !recherche.isBlank() ? recherche.trim() : null;
        Page<ContactPersonnel> page;
        if (terme != null) {
            page = repository.findByNomContainingIgnoreCaseOrEmailContainingIgnoreCase(
                    terme, terme, pageable);
        } else if (actif != null) {
            page = repository.findByActifOrderByNomAsc(actif, pageable);
        } else {
            page = repository.findAll(pageable);
        }
        return page.map(ContactPersonnelMapper::toResponse);
    }

    @Transactional(readOnly = true)
    public java.util.List<ContactPersonnelResponse> getActifs() {
        return repository.findByActifTrueOrderByNomAsc().stream()
                .map(ContactPersonnelMapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public ContactPersonnelResponse getById(Integer id) {
        return ContactPersonnelMapper.toResponse(getEntity(id));
    }

    @Transactional
    public ContactPersonnelResponse create(CreateContactPersonnelRequest request) {
        String email = normaliserEmail(request.email());
        verifierEmailLibre(email, null);
        ContactPersonnel contact = ContactPersonnel.builder()
                .nom(request.nom().trim())
                .telephone(videOuNull(request.telephone()))
                .email(email)
                .actif(request.actif() == null || request.actif())
                .poste(videOuNull(request.poste()))
                .build();
        contact = repository.save(contact);
        auditService.log(AuditActions.CREATE, "CONTACT", "ContactPersonnel",
                contact.getId().longValue(), null, contact.getNom() + " : " + contact.getEmail());
        return ContactPersonnelMapper.toResponse(contact);
    }

    @Transactional
    public ContactPersonnelResponse update(Integer id, UpdateContactPersonnelRequest request) {
        ContactPersonnel contact = getEntity(id);
        String email = normaliserEmail(request.email());
        verifierEmailLibre(email, id);
        contact.setNom(request.nom().trim());
        contact.setTelephone(videOuNull(request.telephone()));
        contact.setEmail(email);
        contact.setActif(request.actif() == null || request.actif());
        contact.setPoste(videOuNull(request.poste()));
        contact = repository.save(contact);
        auditService.log(AuditActions.UPDATE, "CONTACT", "ContactPersonnel",
                contact.getId().longValue(), null, contact.getNom() + " : " + contact.getEmail());
        return ContactPersonnelMapper.toResponse(contact);
    }

    @Transactional
    public ContactPersonnelResponse setActif(Integer id, boolean actif) {
        ContactPersonnel contact = getEntity(id);
        boolean precedent = Boolean.TRUE.equals(contact.getActif());
        contact.setActif(actif);
        contact = repository.save(contact);
        auditService.log(AuditActions.UPDATE, "CONTACT", "ContactPersonnel",
                contact.getId().longValue(), "actif : " + precedent, "actif : " + actif);
        return ContactPersonnelMapper.toResponse(contact);
    }

    @Transactional
    public void delete(Integer id) {
        ContactPersonnel contact = getEntity(id);
        repository.delete(contact);
        auditService.log(AuditActions.DELETE, "CONTACT", "ContactPersonnel",
                id.longValue(), contact.getNom() + " : " + contact.getEmail(), null);
    }

    private ContactPersonnel getEntity(Integer id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException(
                ErrorMessages.introuvable("Contact du personnel", id)));
    }

    private void verifierEmailLibre(String email, Integer idExclu) {
        repository.findByEmailIgnoreCase(email).ifPresent(existant -> {
            if (idExclu == null || !existant.getId().equals(idExclu)) {
                throw new DuplicateResourceException(ErrorMessages.referenceDejaUtilisee(email));
            }
        });
    }

    private String normaliserEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private String videOuNull(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
