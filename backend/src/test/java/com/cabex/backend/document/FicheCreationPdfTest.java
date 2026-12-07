package com.cabex.backend.document;

import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.entity.LigneService;
import com.cabex.backend.document.service.PdfGenerator;
import com.cabex.backend.dossier.entity.DossierAssocie;
import com.cabex.backend.dossier.entity.DossierCreation;
import com.cabex.backend.dossier.entity.DossierAssocie;
import com.cabex.backend.dossier.entity.DossierCreation;
import com.cabex.backend.service.entity.Service;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * La fiche de création reprend la fiche papier (cases, associés,
 * signatures) dans le design proforma.
 */
@ExtendWith(MockitoExtension.class)
class FicheCreationPdfTest {

    @Mock
    private ConfigurationService configurationService;

    @Test
    void pdfFicheGenere() {
        Service service = Service.builder().id(9).nomService("Création d'entreprise")
                .typeService("CREATION").build();
        DemandeService demande = DemandeService.builder().id(126)
                .referenceDemande("DEM-2026-00126")
                .dateDemande(LocalDate.of(2026, 10, 18)).build();
        LigneService ligne = LigneService.builder().id(1).demande(demande)
                .service(service).tarif(new BigDecimal("700000"))
                .debutService(LocalDate.of(2026, 10, 18))
                .finService(LocalDate.of(2027, 2, 28)).build();
        demande.setLignes(Set.of(ligne));
        DossierCreation dossier = DossierCreation.builder().id(1).demande(demande)
                .formeJuridique("SARL").denomination("Sahan Agro SARL")
                .capitalSocial(new BigDecimal("5000000")).nombreAssociesDeclare(2)
                .nomGerant("Nirina Rasoanaivo")
                .associes(List.of(
                        DossierAssocie.builder().nom("Nirina Rasoanaivo")
                                .partSociale("60 %").ordre(0).build()))
                .build();

        byte[] pdf = new PdfGenerator(configurationService).ficheCreation(demande, dossier);

        assertNotNull(pdf);
        assertTrue(pdf.length > 1000);
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
    }

    private String extraireTexte(byte[] pdf) {
        try (com.lowagie.text.pdf.PdfReader lecteur = new com.lowagie.text.pdf.PdfReader(pdf)) {
            com.lowagie.text.pdf.parser.PdfTextExtractor extracteur =
                    new com.lowagie.text.pdf.parser.PdfTextExtractor(lecteur);
            StringBuilder sb = new StringBuilder();
            for (int page = 1; page <= lecteur.getNumberOfPages(); page++) {
                sb.append(extracteur.getTextFromPage(page));
            }
            return sb.toString().replace('\u00A0', ' ').replace('\u202F', ' ')
                    .replaceAll("\\s+", " ");
        } catch (Exception e) {
            throw new IllegalStateException("Lecture du PDF généré impossible", e);
        }
    }

    @Test
    void pdfRecapitulatifStandardGenere() {
        com.cabex.backend.client.entity.Societe societe =
                com.cabex.backend.client.entity.Societe.builder().id(1)
                        .nomSociete("Atlas Conseil").build();
        DemandeService demande = DemandeService.builder().id(17)
                .referenceDemande("DEM-2026-00017")
                .dateDemande(LocalDate.of(2026, 10, 18)).societe(societe).build();
        LigneService ligne = LigneService.builder().id(1).demande(demande)
                .service(Service.builder().id(1).nomService("Audit comptable").build())
                .tarif(new BigDecimal("2000000"))
                .debutService(LocalDate.of(2026, 10, 18))
                .finService(LocalDate.of(2026, 12, 16)).build();
        demande.setLignes(Set.of(ligne));

        byte[] pdf = new PdfGenerator(configurationService).recapitulatifDemande(demande);

        assertNotNull(pdf);
        assertTrue(pdf.length > 1000);
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
    }

    @Test
    void recapitulatifAfficheLaDescriptionMiseEnFormeDuService() {
        DemandeService demande = DemandeService.builder().id(18)
                .referenceDemande("DEM-2026-00018")
                .dateDemande(LocalDate.of(2026, 10, 18)).build();
        LigneService ligne = LigneService.builder().id(1).demande(demande)
                .service(Service.builder().id(1).nomService("Audit comptable")
                        .description("<p>Description <strong>gras</strong> et <em>italique</em>"
                                + "<br>ligne deux</p>")
                        .build())
                .tarif(new BigDecimal("2000000")).build();
        demande.setLignes(Set.of(ligne));

        byte[] pdf = new PdfGenerator(configurationService).recapitulatifDemande(demande);
        String texte = extraireTexte(pdf);

        assertTrue(texte.contains("Description gras et italique"), texte);
        assertTrue(texte.contains("ligne deux"), texte);
        assertFalse(texte.contains("<strong>"), texte);
    }
}
