package com.cabex.backend.service.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
import org.jsoup.select.Elements;

import java.util.Set;

/**
 * Nettoie le HTML produit par l'éditeur de description d'un service.
 * Seules les balises de mise en forme simples sont conservées ; tout attribut
 * arbitraire (scripts, événements, styles, URL) est supprimé.
 */
public final class ServiceDescriptionSanitizer {

    /** Polices proposées par l'éditeur ; toute autre valeur est ignorée. */
    private static final Set<String> POLICES = Set.of(
            "Arial", "Times New Roman", "Georgia", "Courier New", "Verdana", "Tahoma", "Impact");

    private static final Safelist SAFELIST = Safelist.none()
            .addTags("p", "div", "br", "strong", "b", "em", "i", "u", "s", "ul", "ol", "li", "font")
            .addAttributes("font", "face");

    private ServiceDescriptionSanitizer() {
    }

    /** Retourne un HTML sûr, ou {@code null} si la description est vide. */
    public static String nettoyer(String html) {
        if (html == null || html.isBlank()) {
            return null;
        }
        String nettoye = Jsoup.clean(html, "", SAFELIST,
                new Document.OutputSettings().prettyPrint(false));
        Document document = Jsoup.parseBodyFragment(nettoye);
        Elements polices = document.select("font[face]");
        for (Element police : polices) {
            if (!POLICES.contains(police.attr("face"))) {
                police.removeAttr("face");
            }
        }
        String resultat = document.body().html();
        return resultat == null || resultat.isBlank() ? null : resultat;
    }
}
