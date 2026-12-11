package com.cabex.backend.client;

import com.cabex.backend.client.entity.ClientResponsable;
import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.client.repository.ClientResponsableRepository;
import com.cabex.backend.client.repository.SocieteRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Recherche paginée des responsables : nom, contact, email et société (H2). */
@DataJpaTest
class ClientResponsableRepositoryTest {

    @Autowired
    private ClientResponsableRepository responsableRepository;
    @Autowired
    private SocieteRepository societeRepository;

    private void responsable(String nom, String email, String nomSociete) {
        Societe societe = societeRepository.save(
                Societe.builder().nomSociete(nomSociete).actif(true).build());
        responsableRepository.save(ClientResponsable.builder()
                .societe(societe).nomClient(nom).email(email).actif(true).build());
    }

    @Test
    void rechercheParNomDeSociete() {
        responsable("Andry", "andry@cabex.mg", "TechPro");
        responsable("Soa", "soa@cabex.mg", "Atlas Conseil");

        var page = responsableRepository.rechercher(
                "techpro", null, null, PageRequest.of(0, 10));

        assertEquals(1, page.getTotalElements());
        assertEquals("Andry", page.getContent().get(0).getNomClient());
    }

    @Test
    void rechercheParNomContactOuEmail() {
        responsable("Andry", "andry@cabex.mg", "TechPro");

        assertEquals(1, responsableRepository
                .rechercher("andry", null, null, PageRequest.of(0, 10)).getTotalElements());
        assertEquals(1, responsableRepository
                .rechercher("cabex.mg", null, null, PageRequest.of(0, 10)).getTotalElements());
    }
}
