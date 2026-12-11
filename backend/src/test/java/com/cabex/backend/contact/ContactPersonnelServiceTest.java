package com.cabex.backend.contact;

import com.cabex.backend.audit.service.AuditService;
import com.cabex.backend.contact.dto.CreateContactPersonnelRequest;
import com.cabex.backend.contact.entity.ContactPersonnel;
import com.cabex.backend.contact.repository.ContactPersonnelRepository;
import com.cabex.backend.contact.service.ContactPersonnelService;
import com.cabex.backend.exception.DuplicateResourceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Référentiel des contacts du personnel du cabinet. */
@ExtendWith(MockitoExtension.class)
class ContactPersonnelServiceTest {

    @Mock private ContactPersonnelRepository repository;
    @Mock private AuditService auditService;

    private ContactPersonnelService service;

    @BeforeEach
    void setUp() {
        service = new ContactPersonnelService(repository, auditService);
    }

    @Test
    void createNormaliseEmailEtTraceEnAudit() {
        when(repository.findByEmailIgnoreCase("jean@cabex.mg")).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> {
            ContactPersonnel contact = inv.getArgument(0);
            contact.setId(1);
            return contact;
        });

        var reponse = service.create(new CreateContactPersonnelRequest(
                " Jean ", "0340000000", " JEAN@CABEX.MG ", true, "Comptable"));

        assertEquals("Jean", reponse.nom());
        assertEquals("jean@cabex.mg", reponse.email());
        assertTrue(reponse.actif());
        verify(auditService).log(eq("CREATE"), eq("CONTACT"), eq("ContactPersonnel"),
                any(), isNull(), contains("jean@cabex.mg"));
    }

    @Test
    void emailDupliqueRefuse() {
        when(repository.findByEmailIgnoreCase("jean@cabex.mg")).thenReturn(Optional.of(
                ContactPersonnel.builder().id(2).nom("Jean").email("jean@cabex.mg").build()));

        assertThrows(DuplicateResourceException.class, () -> service.create(
                new CreateContactPersonnelRequest("Autre Jean", null, "jean@cabex.mg", true, null)));
        verify(repository, never()).save(any());
    }

    @Test
    void seulsLesContactsActifsSontRenvoyesPourLesCopies() {
        when(repository.findByActifTrueOrderByNomAsc()).thenReturn(List.of(
                ContactPersonnel.builder().id(1).nom("Jean").email("jean@cabex.mg").actif(true).build()));

        var actifs = service.getActifs();

        assertEquals(1, actifs.size());
        assertEquals("jean@cabex.mg", actifs.get(0).email());
    }
}
