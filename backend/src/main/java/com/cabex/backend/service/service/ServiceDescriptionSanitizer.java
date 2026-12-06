package com.cabex.backend.service.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nettoie le HTML produit par l'éditeur de description d'un service, sans
 * dépendance externe : seules les balises de mise en forme simples sont
 * conservées, tous les attributs arbitraires sont supprimés.
 */
public final class ServiceDescriptionSanitizer {

    /** Polices proposées par l'éditeur ; toute autre valeur est ignorée. */
    private static final Set<String> POLICES = Set.of(
            "Arial", "Times New Roman", "Georgia", "Courier New", "Verdana", "Tahoma", "Impact");

    private static final Set<String> BALISES_AUTORISEES = Set.of(
            "p", "div", "br", "strong", "b", "em", "i", "u", "s", "ul", "ol", "li", "font", "span");

    /** Balises sans contenu (pas de fermeture à émettre). */
    private static final Set<String> BALISES_VIDES = Set.of("br");

    /** Balises dont tout le contenu doit être écarté (et pas seulement la balise). */
    private static final Set<String> CONTENU_SUPPRIME = Set.of(
            "script", "style", "iframe", "object", "svg", "math");

    private static final Pattern TOKEN = Pattern.compile(
            "<!--.*?-->|<[^>]*>|[^<]+", Pattern.DOTALL);

    private static final Pattern PATTERN_FACE = Pattern.compile(
            "(?i)\\bface\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");

    private static final Pattern PATTERN_STYLE = Pattern.compile(
            "(?i)\\bstyle\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");

    private static final Pattern REGLE_GRAS = Pattern.compile(
            "(?i)^font-weight\\s*:\\s*(bold|[6-9]00)$");
    private static final Pattern REGLE_ITALIQUE = Pattern.compile(
            "(?i)^font-style\\s*:\\s*(italic|oblique)$");
    private static final Pattern REGLE_SOULIGNE = Pattern.compile(
            "(?i)^(text-decoration|text-decoration-line)\\s*:\\s*underline");
    private static final Pattern REGLE_POLICE = Pattern.compile(
            "(?i)^font-family\\s*:\\s*(.+)$");

    private ServiceDescriptionSanitizer() {
    }

    /** Retourne un HTML sûr, ou {@code null} si la description est vide. */
    public static String nettoyer(String html) {
        if (html == null || html.isBlank()) {
            return null;
        }

        StringBuilder sortie = new StringBuilder();
        Matcher tokens = TOKEN.matcher(html);
        String ignorerJusquA = null;

        while (tokens.find()) {
            String token = tokens.group();

            if (ignorerJusquA != null) {
                if (token.equalsIgnoreCase(ignorerJusquA)) {
                    ignorerJusquA = null;
                }
                continue;
            }
            if (token.startsWith("<!--") || !token.startsWith("<")) {
                if (!token.startsWith("<!--")) {
                    sortie.append(token);
                }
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

            if (!BALISES_AUTORISEES.contains(nom)) {
                if (!fermeture && CONTENU_SUPPRIME.contains(nom)) {
                    ignorerJusquA = "</" + nom + ">";
                }
                continue;
            }

            if (fermeture) {
                if (!BALISES_VIDES.contains(nom)) {
                    sortie.append("</").append(nom).append('>');
                }
                continue;
            }

            sortie.append('<').append(nom);
            if ("font".equals(nom)) {
                Matcher face = PATTERN_FACE.matcher(interieur);
                if (face.find()) {
                    String police = valeurAttribut(face);
                    if (police != null && POLICES.contains(police)) {
                        sortie.append(" face=\"").append(police).append('"');
                    }
                }
            } else if ("span".equals(nom)) {
                Matcher style = PATTERN_STYLE.matcher(interieur);
                if (style.find()) {
                    String nettoye = nettoyerStyle(valeurAttribut(style));
                    if (!nettoye.isEmpty()) {
                        sortie.append(" style=\"").append(nettoye).append('"');
                    }
                }
            }
            sortie.append('>');
        }

        String resultat = sortie.toString().trim();
        return resultat.isEmpty() ? null : resultat;
    }

    private static String valeurAttribut(Matcher matcher) {
        return matcher.group(1) != null ? matcher.group(1)
                : matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
    }

    /** Ne garde que les déclarations CSS de mise en forme autorisées. */
    private static String nettoyerStyle(String style) {
        if (style == null || style.isBlank()) {
            return "";
        }
        List<String> conservees = new ArrayList<>();
        for (String morceau : style.split(";")) {
            String regle = morceau.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            if (REGLE_GRAS.matcher(regle).matches()
                    || REGLE_ITALIQUE.matcher(regle).matches()
                    || REGLE_SOULIGNE.matcher(regle).find()) {
                conservees.add(regle);
                continue;
            }
            Matcher police = REGLE_POLICE.matcher(regle);
            if (police.matches()) {
                String famille = police.group(1).split(",")[0]
                        .replace("\"", "").replace("'", "").trim();
                if (POLICES.contains(famille)) {
                    conservees.add("font-family: " + famille);
                }
            }
        }
        return String.join("; ", conservees);
    }
}
