package com.cabex.backend.contact.mapper;

import com.cabex.backend.contact.dto.ContactPersonnelResponse;
import com.cabex.backend.contact.entity.ContactPersonnel;

public final class ContactPersonnelMapper {

    private ContactPersonnelMapper() {
    }

    public static ContactPersonnelResponse toResponse(ContactPersonnel contact) {
        if (contact == null) {
            return null;
        }
        return new ContactPersonnelResponse(
                contact.getId(),
                contact.getNom(),
                contact.getTelephone(),
                contact.getEmail(),
                contact.getActif(),
                contact.getPoste());
    }
}
