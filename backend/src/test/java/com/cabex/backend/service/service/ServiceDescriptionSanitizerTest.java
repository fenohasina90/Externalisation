package com.cabex.backend.service.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Sécurité et fidélité du HTML issue de l'éditeur de description. */
class ServiceDescriptionSanitizerTest {

    @Test
    void conserveMiseEnFormeSimpleEtRetoursALigne() {
        String html = "<p>Text <strong>gras</strong>, <em>italique</em>, <u>souligné</u>"
                + "<br>deuxième ligne</p>";

        String propre = ServiceDescriptionSanitizer.nettoyer(html);

        assertTrue(propre.contains("<strong>gras</strong>"), propre);
        assertTrue(propre.contains("<em>italique</em>"), propre);
        assertTrue(propre.contains("<u>souligné</u>"), propre);
        assertTrue(propre.contains("<br>"), propre);
    }

    @Test
    void supprimeScriptsEtAttributsEvenementiels() {
        String html = "<p onclick=\"alert(1)\">Bonjour<script>alert('x')</script>"
                + "<img src=x onerror=alert(2)></p>";

        String propre = ServiceDescriptionSanitizer.nettoyer(html);

        assertTrue(propre.contains("Bonjour"), propre);
        assertFalse(propre.contains("script"), propre);
        assertFalse(propre.contains("onclick"), propre);
        assertFalse(propre.contains("onerror"), propre);
        assertFalse(propre.contains("img"), propre);
    }

    @Test
    void policesConnuesConserveesLesAutresIgnorees() {
        String html = "<font face=\"Arial\">A</font> <font face=\"javascript:evil\">B</font>";

        String propre = ServiceDescriptionSanitizer.nettoyer(html);

        assertTrue(propre.contains("face=\"Arial\""), propre);
        assertFalse(propre.contains("javascript:"), propre);
    }

    @Test
    void conserveLaMiseEnFormeCssDesSpanSansGarderLeReste() {
        String html = "<span style=\"font-weight: bold; font-style: italic; "
                + "text-decoration: underline; color: red; background: url(javascript:evil)\">Texte</span>";

        String propre = ServiceDescriptionSanitizer.nettoyer(html);

        assertTrue(propre.contains("font-weight: bold"), propre);
        assertTrue(propre.contains("font-style: italic"), propre);
        assertTrue(propre.contains("text-decoration: underline"), propre);
        assertFalse(propre.contains("color: red"), propre);
        assertFalse(propre.contains("javascript"), propre);
    }

    @Test
    void descriptionVideDonneNull() {
        assertNull(ServiceDescriptionSanitizer.nettoyer(null));
        assertNull(ServiceDescriptionSanitizer.nettoyer("   "));
        assertNull(ServiceDescriptionSanitizer.nettoyer("<script>alert(1)</script>"));
    }
}
