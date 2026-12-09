package com.cabex.backend.document.service;

import com.cabex.backend.service.service.ServiceDescriptionSanitizer;
import com.lowagie.text.Chunk;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Paragraph;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rend le HTML simple produit par l'éditeur de description des services en
 * paragraphes OpenPDF stylés (gras, italique, souligné, barré, polices,
 * retours à la ligne et listes), sans dépendance HTML externe.
 */
final class PdfDescription {

    private static final Pattern TOKEN = Pattern.compile(
            "<!--.*?-->|<[^>]*>|[^<]+", Pattern.DOTALL);
    private static final Pattern STYLE = Pattern.compile(
            "(?i)\\bstyle\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Pattern FACE = Pattern.compile(
            "(?i)\\bface\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");

    private PdfDescription() {
    }

    /** État de mise en forme courant, empilé à chaque balise ouvrante. */
    private static final class Etat {
        final boolean gras;
        final boolean italique;
        final boolean souligne;
        final boolean barre;
        final String police;

        Etat(boolean gras, boolean italique, boolean souligne, boolean barre, String police) {
            this.gras = gras;
            this.italique = italique;
            this.souligne = souligne;
            this.barre = barre;
            this.police = police;
        }
    }

    /** Retourne un paragraphe (éventuellement vide) prêt à être inséré dans une cellule. */
    static Paragraph rendre(String html, PdfStyleFacture st) {
        return rendre(html, st, 1f);
    }

    /**
     * Variante avec facteur de taille : permet d'afficher la description plus
     * petit que le nom du service dans un document dense.
     */
    static Paragraph rendre(String html, PdfStyleFacture st, float facteurTaille) {
        Paragraph paragraphe = new Paragraph();
        paragraphe.setLeading(st.petit.getSize() * facteurTaille * 1.3f);
        String propre = ServiceDescriptionSanitizer.nettoyer(html);
        if (propre == null) {
            return paragraphe;
        }

        Deque<Etat> pile = new ArrayDeque<>();
        Etat courant = new Etat(false, false, false, false, null);
        boolean debut = true;
        Matcher tokens = TOKEN.matcher(propre);

        while (tokens.find()) {
            String token = tokens.group();
            if (token.startsWith("<!--")) {
                continue;
            }
            if (!token.startsWith("<")) {
                paragraphe.add(new Chunk(texte(token), police(courant, st, facteurTaille)));
                debut = false;
                continue;
            }

            String interieur = token.substring(1, token.length() - 1).trim();
            boolean fermeture = interieur.startsWith("/");
            if (fermeture) {
                interieur = interieur.substring(1).trim();
            }
            if (interieur.endsWith("/")) {
                interieur = interieur.substring(0, interieur.length() - 1).trim();
            }
            String nom = interieur.split("[\\s/>]+", 2)[0].toLowerCase(Locale.ROOT);
            if (nom.isEmpty()) {
                continue;
            }

            if (fermeture) {
                if (!pile.isEmpty()) {
                    courant = pile.pop();
                }
                continue;
            }

            pile.push(courant);
            boolean gras = courant.gras;
            boolean italique = courant.italique;
            boolean souligne = courant.souligne;
            boolean barre = courant.barre;
            String police = courant.police;

            switch (nom) {
                case "strong", "b" -> gras = true;
                case "em", "i" -> italique = true;
                case "u" -> souligne = true;
                case "s" -> barre = true;
                case "font" -> {
                    Matcher face = FACE.matcher(interieur);
                    if (face.find()) {
                        police = valeur(face);
                    }
                }
                case "span" -> {
                    Matcher style = STYLE.matcher(interieur);
                    if (style.find()) {
                        String css = valeur(style).toLowerCase(Locale.ROOT);
                        if (css.contains("font-weight:bold") || css.matches(".*font-weight:\\s*[6-9]00.*")) {
                            gras = true;
                        }
                        if (css.contains("font-style:italic") || css.contains("font-style:oblique")) {
                            italique = true;
                        }
                        if (css.contains("text-decoration:underline")) {
                            souligne = true;
                        }
                        Matcher famille = Pattern.compile("font-family\\s*:\\s*([^;]+)")
                                .matcher(css);
                        if (famille.find()) {
                            police = famille.group(1).replace("\"", "").replace("'", "").trim();
                        }
                    }
                }
                default -> {
                    // p, div, br, ul, ol, li : simple saut de ligne.
                }
            }
            courant = new Etat(gras, italique, souligne, barre, police);

            if (nom.equals("br")) {
                paragraphe.add(new Chunk("\n", police(courant, st, facteurTaille)));
                debut = false;
                pile.pop();
                courant = pile.peek() != null ? pile.peek() : courant;
            } else if (!debut && (nom.equals("p") || nom.equals("div")
                    || nom.equals("li") || nom.equals("ul") || nom.equals("ol"))) {
                paragraphe.add(new Chunk("\n", police(courant, st, facteurTaille)));
            }
        }
        return paragraphe;
    }

    private static String texte(String brut) {
        return brut.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ");
    }

    private static String valeur(Matcher attribut) {
        return attribut.group(1) != null ? attribut.group(1)
                : attribut.group(2) != null ? attribut.group(2) : attribut.group(3);
    }

    private static Font police(Etat etat, PdfStyleFacture st, float facteurTaille) {
        int style = Font.NORMAL;
        if (etat.gras) style |= Font.BOLD;
        if (etat.italique) style |= Font.ITALIC;
        if (etat.souligne) style |= Font.UNDERLINE;
        if (etat.barre) style |= Font.STRIKETHRU;
        String base = switch (etat.police == null ? "" : etat.police) {
            case "Times New Roman" -> FontFactory.TIMES;
            case "Courier New" -> FontFactory.COURIER;
            default -> FontFactory.HELVETICA;
        };
        return FontFactory.getFont(base, st.petit.getSize() * facteurTaille, style, PdfTheme.TEXTE);
    }
}
