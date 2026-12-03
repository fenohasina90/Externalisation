package com.cabex.backend.document;

import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.document.service.PdfGenerator;
import com.cabex.backend.facture.dto.FactureValideeFicheResponse;
import com.cabex.backend.facture.dto.FactureValideeFicheResponse.PaiementFicheItem;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.lenient;

/** Vérifie que les exports facturation client contiennent les références bancaires et les bonnes cases de signature. */
@ExtendWith(MockitoExtension.class)
class FacturationClientExportTest {

    @Mock
    private ConfigurationService configurationService;

    private PdfGenerator generateur;

    @BeforeEach
    void setUp() {
        lenient().when(configurationService.lireValeur("TAUX_TVA", "0")).thenReturn("0");
        generateur = new PdfGenerator(configurationService);
    }

    private Societe societe() {
        return Societe.builder().id(7).nomSociete("TechPro Madagascar").build();
    }

    private List<FactureValideeFicheResponse> fiches() {
        PaiementFicheItem virement = new PaiementFicheItem(
                1, "PAY-2026-00001", "Virement bancaire", "VIREMENT",
                LocalDate.of(2026, 11, 18), new BigDecimal("600000"),
                "VIR-2026-1004", "BNI MADAGASCAR", null, null, "Andry");
        PaiementFicheItem cheque = new PaiementFicheItem(
                2, "PAY-2026-00002", "Chèque", "CHEQUE",
                LocalDate.of(2026, 11, 19), new BigDecimal("400000"),
                null, "BOA MADAGASCAR", "00004521", "Chèque remis au cabinet", "Andry");
        FactureValideeFicheResponse fiche = new FactureValideeFicheResponse(
                1, "00001EXT/TNR/2026", "GENERALE", null, null, 17,
                "DEM-17112026EXT00017", "Prestation fiscale", "PRESTATION", null,
                new BigDecimal("1000000"), new BigDecimal("1000000"), BigDecimal.ZERO,
                LocalDate.of(2026, 11, 18), List.of(virement, cheque), List.of());
        return List.of(fiche);
    }

    private String extraireTextePdf(byte[] pdf) throws Exception {
        try (com.lowagie.text.pdf.PdfReader lecteur =
                     new com.lowagie.text.pdf.PdfReader(pdf)) {
            StringBuilder sb = new StringBuilder();
            for (int page = 1; page <= lecteur.getNumberOfPages(); page++) {
                sb.append(new com.lowagie.text.pdf.parser.PdfTextExtractor(lecteur)
                        .getTextFromPage(page));
            }
            return sb.toString()
                    .replace('\u00A0', ' ')
                    .replace('\u202F', ' ')
                    .replace('\u2009', ' ')
                    .replaceAll("\\s+", " ");
        }
    }

    @Test
    void pdfAfficheReferencesBancairesEtCasesSignature() {
        byte[] pdf = generateur.facturationClientPdf(
                societe(), fiches(), null, null, "desc", null);

        assertNotNull(pdf);
        assertTrue(pdf.length > 1000);
        try {
            String texte = extraireTextePdf(pdf);
            assertTrue(texte.contains("Réf. virement : VIR-2026-1004"));
            assertTrue(texte.contains("Banque : BNI MADAGASCAR"));
            assertTrue(texte.contains("Chèque n° 00004521"));
            assertTrue(texte.contains("Banque : BOA MADAGASCAR"));
            assertTrue(texte.contains("Responsable Traitement"));
            assertTrue(texte.contains("Dossier client"));
            assertTrue(texte.contains("Contrôleur de gestion"));
            assertTrue(texte.contains("Observation"));
            assertTrue(texte.contains("Mode paiement"));
            assertFalse(texte.contains("Manager"));
        } catch (Exception e) {
            throw new IllegalStateException("Lecture du PDF généré impossible", e);
        }
    }

    @Test
    void excelAfficheReferencesBancairesEtCasesSignature() throws Exception {
        byte[] xlsx = generateur.facturationClientExcel(
                societe(), fiches(), null, null, "desc", null);

        assertNotNull(xlsx);
        StringBuilder contenu = new StringBuilder();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            assertEquals("Facturation", wb.getSheetName(0));
            var sheet = wb.getSheetAt(0);
            for (var row : sheet) {
                for (var cell : row) {
                    if (cell != null) {
                        contenu.append(cell.toString()).append(' ');
                    }
                }
            }
        }
        String texte = contenu.toString();
        assertTrue(texte.contains("VIR-2026-1004"));
        assertTrue(texte.contains("BNI MADAGASCAR"));
        assertTrue(texte.contains("00004521"));
        assertTrue(texte.contains("BOA MADAGASCAR"));
        assertTrue(texte.contains("Responsable Traitement"));
        assertTrue(texte.contains("Dossier client"));
        assertTrue(texte.contains("Contrôleur de gestion"));
        assertTrue(texte.contains("Observation"));
        assertTrue(texte.contains("Mode paiement"));
        assertFalse(texte.contains("Manager"));
    }
}
