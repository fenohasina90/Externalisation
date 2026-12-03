package com.cabex.backend.document.service;

import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.facture.dto.FactureValideeFicheResponse;
import com.cabex.backend.facture.dto.ObjetLigne;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;

import java.awt.Color;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Facturation d'un client au format PDF (onglet « Facturation » de la fiche client).
 *
 * <p>Toutes les factures validées liées au client, rendues une par une, chacune
 * avec les paiements qui lui sont liés. La désignation de chaque facture liste
 * tous les services facturés avec leur type (Prestation / Abonnement / Débours,
 * mois en fin pour l'abonnement). Le filtre de dates porte sur la date de chaque
 * facture, l'ordre des dates (croissant / décroissant) et la recherche libre.</p>
 *
 * <p>Mise en page : bandeau de synthèse (période, totaux), puis tableau où chaque
 * facture est mise en évidence (fond teinté + filet de séparation) et ses
 * règlements sont rendus en dessous, plus discrets.</p>
 */
final class PdfFacturationClient {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // --- Couleurs locales (en complément de PdfTheme) ---
    private static final Color FOND_FACTURE = new Color(0xF2F5FA);
    private static final Color FOND_TAG_FACTURE = new Color(0xE1E8F4);
    private static final Color FOND_TOTAL = new Color(0xE6ECF5);
    private static final Color BORDURE_FORTE = new Color(0xB8C2D0);
    private static final Color GRIS_REGLEMENT = new Color(0x4A4A4A);
    private static final Color VERT = new Color(0x1F6B3F);
    private static final Color FOND_OK = new Color(0xE3F2E8);
    private static final Color FOND_PARTIEL = new Color(0xFFF1D6);
    private static final Color FOND_IMPAYE = new Color(0xFBE4E2);
    private static final Color TEXTE_PARTIEL = new Color(0x8A5200);

    // --- Polices du tableau ---
    private static final Font F_ROUGE = PdfTheme.font(8.5f, Font.BOLD, PdfTheme.ROUGE);
    private static final Font F_TH = PdfTheme.font(7.5f, Font.BOLD, Color.WHITE);
    private static final Font F_TD = PdfTheme.font(8.5f, Font.NORMAL, PdfTheme.TEXTE);
    private static final Font F_TD_GRAS = PdfTheme.font(8.5f, Font.BOLD, PdfTheme.TEXTE);
    private static final Font F_PREST = PdfTheme.font(8.5f, Font.BOLD, new Color(0x1E4F8F));
    private static final Font F_DEB = PdfTheme.font(8.5f, Font.BOLD, new Color(0x8A5200));
    private static final Font F_ABO = PdfTheme.font(8.5f, Font.BOLD, new Color(0x1F6B3F));

    // Règlements : même famille, plus petits, mais gris foncé (et non plus gris clair italique)
    private static final Font F_REG_TXT = PdfTheme.font(8f, Font.NORMAL, GRIS_REGLEMENT);
    private static final Font F_REG_DETAIL = PdfTheme.font(8f, Font.BOLD, GRIS_REGLEMENT);
    private static final Font F_REG_MONTANT = PdfTheme.font(8f, Font.BOLD, VERT);
    private static final Font F_REGL = PdfTheme.font(7.5f, Font.BOLD, VERT);
    private static final Font F_FACT = PdfTheme.font(7.5f, Font.BOLD, PdfTheme.PRIMAIRE);

    // Statuts
    private static final Font F_ST_OK = PdfTheme.font(8f, Font.BOLD, VERT);
    private static final Font F_ST_PARTIEL = PdfTheme.font(8f, Font.BOLD, TEXTE_PARTIEL);
    private static final Font F_ST_IMPAYE = PdfTheme.font(8f, Font.BOLD, PdfTheme.ROUGE);

    // Totaux
    private static final Font F_TOT = PdfTheme.font(9.5f, Font.BOLD, PdfTheme.TEXTE);
    private static final Font F_TOT_ROUGE = PdfTheme.font(9.5f, Font.BOLD, PdfTheme.ROUGE);

    // Bandeau de synthèse
    private static final Font F_CARTE_LABEL = PdfTheme.font(7f, Font.BOLD, PdfTheme.GRIS_TEXTE);
    private static final Font F_CARTE_VALEUR = PdfTheme.font(13f, Font.BOLD, PdfTheme.TEXTE);
    private static final Font F_CARTE_VALEUR_ROUGE = PdfTheme.font(13f, Font.BOLD, PdfTheme.ROUGE);
    private static final Font F_CARTE_VALEUR_VERT = PdfTheme.font(13f, Font.BOLD, VERT);
    private static final Font F_CARTE_PERIODE = PdfTheme.font(10.5f, Font.BOLD, PdfTheme.TEXTE);
    private static final Font F_CARTE_SOUS = PdfTheme.font(7.5f, Font.NORMAL, PdfTheme.GRIS_TEXTE);

    private PdfFacturationClient() {
    }

    static byte[] generer(Societe societe,
                          List<FactureValideeFicheResponse> fiches,
                          LocalDate debut, LocalDate fin, String ordre, String recherche) {
        boolean ordreAsc = "ASC".equalsIgnoreCase(ordre);
        List<FactureValideeFicheResponse> liste = filtrer(fiches, debut, fin, ordreAsc, recherche);
        String client = societe != null && societe.getNomSociete() != null
                ? societe.getNomSociete() : "—";
        int idClient = societe != null && societe.getId() != null ? societe.getId() : 0;
        String enteteLigne = client + "  ·  " + codeSociete(idClient);
        return PdfDocument.generer(new com.lowagie.text.Rectangle(842, 595),
                PdfDocument.MiseEnPage.FACTURATION, enteteLigne,
                "Facturation client — " + client,
                doc -> ecrire(doc, liste, debut, fin, ordreAsc),
                "Erreur de génération du PDF de facturation client");
    }

    // ------------------------------------------------------------------
    // Filtre (mêmes règles que le frontend)
    // ------------------------------------------------------------------

    private static List<FactureValideeFicheResponse> filtrer(List<FactureValideeFicheResponse> fiches,
                                                             LocalDate debut, LocalDate fin,
                                                             boolean asc, String recherche) {
        Comparator<LocalDate> cmp = asc
                ? Comparator.nullsLast(Comparator.naturalOrder())
                : Comparator.nullsLast(Comparator.reverseOrder());
        String terme = recherche != null ? recherche.trim().toLowerCase() : "";
        java.util.function.Predicate<FactureValideeFicheResponse> matchRecherche = f -> {
            if (terme.isEmpty()) {
                return true;
            }
            StringBuilder hay = new StringBuilder();
            hay.append(f.referenceFactureValidee() != null ? f.referenceFactureValidee() : "").append(' ');
            hay.append(f.referenceDemande() != null ? f.referenceDemande() : "").append(' ');
            f.objets().forEach(o -> hay.append(o.libelle() != null ? o.libelle() : "").append(' '));
            f.paiements().forEach(p -> {
                hay.append(p.referencePaiement() != null ? p.referencePaiement() : "").append(' ');
                hay.append(p.referenceVirement() != null ? p.referenceVirement() : "").append(' ');
                hay.append(p.numeroCheque() != null ? p.numeroCheque() : "").append(' ');
                hay.append(p.banque() != null ? p.banque() : "").append(' ');
                hay.append(p.commentaire() != null ? p.commentaire() : "").append(' ');
            });
            return hay.toString().toLowerCase().contains(terme);
        };
        return fiches.stream()
                .filter(f -> inRange(f.dateFactureValidee(), debut, fin))
                .filter(matchRecherche)
                .sorted(Comparator.comparing(FactureValideeFicheResponse::dateFactureValidee, cmp)
                        .thenComparing(FactureValideeFicheResponse::id,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private static boolean inRange(LocalDate date, LocalDate debut, LocalDate fin) {
        if (debut == null && fin == null) {
            return true;
        }
        if (date == null) {
            return false;
        }
        if (debut != null && date.isBefore(debut)) {
            return false;
        }
        return fin == null || !date.isAfter(fin);
    }

    private static BigDecimal nullToZero(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    /** Couleur de police du préfixe selon le type de ligne (designation colorée). */
    private static Font fontTypeObjet(String type) {
        return switch (type != null ? type : "") {
            case "PRESTATION" -> F_PREST;
            case "DEBOURS" -> F_DEB;
            case "ABONNEMENT_MENSUEL" -> F_ABO;
            default -> F_TD_GRAS;
        };
    }

    /** Préfixe lisible du type d'une ligne d'objet, utilisé dans la désignation. */
    private static String prefixObjet(String type) {
        return switch (type != null ? type : "") {
            case "PRESTATION" -> "Prestation";
            case "DEBOURS" -> "Débours";
            case "ABONNEMENT_MENSUEL" -> "Abonnement";
            default -> type != null ? type : "—";
        };
    }

    /** Paragraphe de désignation multi-lignes : préfixe coloré selon le type. */
    private static com.lowagie.text.Paragraph paragrapheObjets(FactureValideeFicheResponse f) {
        com.lowagie.text.Paragraph p = new Paragraph();
        p.setLeading(F_TD.getSize() * 1.4f);
        List<ObjetLigne> objets = f.objets();
        if (objets == null || objets.isEmpty()) {
            p.add(new com.lowagie.text.Chunk(PdfFormats.valeur(f.objet()) != null
                    ? PdfFormats.valeur(f.objet()) : "—", F_TD));
            return p;
        }
        int cpt = 0;
        for (ObjetLigne o : objets) {
            if (cpt++ > 0) {
                p.add(com.lowagie.text.Chunk.NEWLINE);
            }
            p.add(new com.lowagie.text.Chunk(prefixObjet(o.type()) + " : ", fontTypeObjet(o.type())));
            p.add(new com.lowagie.text.Chunk(o.libelle() != null ? o.libelle() : "—", F_TD));
        }
        return p;
    }

    /** Cellule DESIGNATION colorée par type de ligne (ligne de facture). */
    private static PdfPCell cellDesig(FactureValideeFicheResponse f) {
        PdfPCell c = new PdfPCell(paragrapheObjets(f));
        c.setBackgroundColor(FOND_FACTURE);
        c.setBorder(Rectangle.NO_BORDER);
        c.setPaddingTop(5);
        c.setPaddingBottom(5);
        c.setPaddingLeft(6);
        c.setPaddingRight(6);
        c.setVerticalAlignment(Element.ALIGN_TOP);
        return facture(c);
    }

    private static String codeSociete(int id) {
        return "CLI-" + String.format("%04d", id);
    }

    private static String statutFacture(BigDecimal montant, BigDecimal paye) {
        BigDecimal m = nullToZero(montant);
        BigDecimal p = nullToZero(paye);
        BigDecimal reste = m.subtract(p).max(BigDecimal.ZERO);
        if (m.signum() <= 0) {
            return "—";
        }
        if (reste.signum() <= 0) {
            return "Soldée";
        }
        return p.signum() > 0 ? "Partielle" : "Impayée";
    }

    // ------------------------------------------------------------------
    // Contenu du document
    // ------------------------------------------------------------------

    private static void ecrire(Document doc, List<FactureValideeFicheResponse> fiches,
                               LocalDate debut, LocalDate fin, boolean asc) {
        if (fiches.isEmpty()) {
            doc.add(new Paragraph("Aucune facture ne correspond aux filtres appliqués.",
                    PdfTheme.F_PETIT_ITALIQUE));
            return;
        }
        doc.add(synthese(fiches, debut, fin, asc));
        doc.add(tableau(fiches));
        doc.add(signatures());
    }

    private static PdfPTable signatures() {
        PdfStyleFacture signaturesStyle = new PdfStyleFacture(PdfStyleFacture.ECHELLES[0]);
        PdfPTable signatures = PdfComposants.signaturesStyle(signaturesStyle, signaturesStyle.hSignature,
                new String[]{"Client"},
                new String[]{"Responsable Traitement", "Dossier client"},
                new String[]{"Responsable Audit", "Contrôleur de gestion"},
                new String[]{"Observation"},
                new String[]{"Mode paiement"});
        signatures.setSpacingBefore(40);
        // Évite que le bloc de signatures soit coupé entre deux pages
        signatures.setKeepTogether(true);
        return signatures;
    }

    // ------------------------------------------------------------------
    // Bandeau de synthèse
    // ------------------------------------------------------------------

    /** Totaux {facturé, encaissé, reste à payer} sur les factures affichées. */
    private static BigDecimal[] totaux(List<FactureValideeFicheResponse> fiches) {
        BigDecimal facture = BigDecimal.ZERO;
        BigDecimal paye = BigDecimal.ZERO;
        for (FactureValideeFicheResponse f : fiches) {
            facture = facture.add(nullToZero(f.montant()));
            paye = paye.add(nullToZero(f.montantPaye()));
        }
        return new BigDecimal[]{facture, paye, facture.subtract(paye).max(BigDecimal.ZERO)};
    }

    private static String periode(LocalDate debut, LocalDate fin) {
        if (debut == null && fin == null) {
            return "Toutes les dates";
        }
        if (debut != null && fin != null) {
            return "Du " + date(debut) + " au " + date(fin);
        }
        return debut != null ? "À partir du " + date(debut) : "Jusqu'au " + date(fin);
    }

    private static PdfPTable synthese(List<FactureValideeFicheResponse> fiches,
                                      LocalDate debut, LocalDate fin, boolean asc) {
        BigDecimal[] t = totaux(fiches);
        int n = fiches.size();
        String sousPeriode = n + (n > 1 ? " factures" : " facture") + "  ·  "
                + (asc ? "du plus ancien au plus récent" : "du plus récent au plus ancien");

        PdfPTable s = new PdfPTable(4);
        s.setWidthPercentage(100);
        s.setWidths(new float[]{1.7f, 1f, 1f, 1f});
        s.setSpacingBefore(4);
        s.setSpacingAfter(10);

        s.addCell(carte("PÉRIODE", periode(debut, fin), sousPeriode,
                F_CARTE_PERIODE, PdfTheme.PRIMAIRE));
        s.addCell(carte("TOTAL FACTURÉ", PdfFormats.formatMontant(t[0]), null,
                F_CARTE_VALEUR, PdfTheme.PRIMAIRE));
        s.addCell(carte("TOTAL ENCAISSÉ", PdfFormats.formatMontant(t[1]), null,
                F_CARTE_VALEUR_VERT, VERT));
        s.addCell(carte("RESTE À PAYER", PdfFormats.formatMontant(t[2]), null,
                t[2].signum() > 0 ? F_CARTE_VALEUR_ROUGE : F_CARTE_VALEUR,
                t[2].signum() > 0 ? PdfTheme.ROUGE : PdfTheme.PRIMAIRE));
        return s;
    }

    private static PdfPCell carte(String label, String valeur, String sous,
                                  Font fontValeur, Color accent) {
        PdfPCell c = new PdfPCell();
        c.setBackgroundColor(FOND_FACTURE);
        c.setBorder(Rectangle.LEFT);
        c.setBorderColorLeft(accent);
        c.setBorderWidthLeft(3f);
        c.setPaddingTop(7);
        c.setPaddingBottom(7);
        c.setPaddingLeft(10);
        c.setPaddingRight(8);
        c.addElement(new Paragraph(label, F_CARTE_LABEL));
        c.addElement(new Paragraph(valeur, fontValeur));
        if (sous != null) {
            c.addElement(new Paragraph(sous, F_CARTE_SOUS));
        }
        return c;
    }

    // ------------------------------------------------------------------
    // Tableau
    // ------------------------------------------------------------------

    private static PdfPTable tableau(List<FactureValideeFicheResponse> fiches) {
        PdfPTable table = new PdfPTable(9);
        table.setWidthPercentage(100);
        table.setWidths(new float[]{0.8f, 1.2f, 0.78f, 1.95f, 0.85f, 0.85f, 0.8f, 0.78f, 0.95f});
        table.setHeaderRows(1);
        table.setSpacingBefore(2);

        th(table, "DATE", Element.ALIGN_LEFT);
        th(table, "RÉFÉRENCE", Element.ALIGN_LEFT);
        th(table, "TYPE", Element.ALIGN_LEFT);
        th(table, "DÉSIGNATION", Element.ALIGN_LEFT);
        th(table, "MONTANT FACTURÉ", Element.ALIGN_RIGHT);
        th(table, "MONTANT ENCAISSÉ", Element.ALIGN_RIGHT);
        th(table, "MONTANT IMPAYÉ", Element.ALIGN_RIGHT);
        th(table, "ÉTAT DE PAIEMENT", Element.ALIGN_CENTER);
        th(table, "OBSERVATION", Element.ALIGN_LEFT);

        for (FactureValideeFicheResponse fiche : fiches) {
            ligneFacture(table, fiche);
            for (FactureValideeFicheResponse.PaiementFicheItem p : fiche.paiements()) {
                ligneReglement(table, p);
            }
        }

        BigDecimal[] t = totaux(fiches);
        BigDecimal resteTotal = t[2];

        PdfPCell lbl = bandeauTotal(cellTd("TOTAL", F_TOT, FOND_TOTAL, true));
        lbl.setColspan(4);
        table.addCell(lbl);
        table.addCell(bandeauTotal(cellMontant(PdfFormats.formatMontant(t[0]), F_TOT, FOND_TOTAL,
                true, true)));
        table.addCell(bandeauTotal(cellMontant(PdfFormats.formatMontant(t[1]), F_TOT, FOND_TOTAL,
                true, true)));
        table.addCell(bandeauTotal(cellMontant(PdfFormats.formatMontant(resteTotal),
                resteTotal.signum() > 0 ? F_TOT_ROUGE : F_TOT, FOND_TOTAL, true, true)));
        table.addCell(bandeauTotal(cellTd("", F_TOT, FOND_TOTAL, true)));
        table.addCell(bandeauTotal(cellTd("", F_TOT, FOND_TOTAL, true)));
        return table;
    }

    private static void ligneFacture(PdfPTable table, FactureValideeFicheResponse fiche) {
        BigDecimal montant = nullToZero(fiche.montant());
        BigDecimal paye = nullToZero(fiche.montantPaye());
        BigDecimal reste = nullToZero(fiche.resteAPayer());

        table.addCell(facture(cellTd(date(fiche.dateFactureValidee()), F_TD, FOND_FACTURE, false)));
        table.addCell(facture(cellTd(PdfFormats.valeur(fiche.referenceFactureValidee()), F_TD_GRAS,
                FOND_FACTURE, false)));
        table.addCell(facture(cellTd("Facture", F_FACT, FOND_TAG_FACTURE, false)));
        table.addCell(cellDesig(fiche));
        table.addCell(facture(cellMontant(PdfFormats.formatMontant(montant), F_TD_GRAS, FOND_FACTURE,
                false, false)));
        table.addCell(facture(cellMontant(PdfFormats.formatMontant(paye), F_TD, FOND_FACTURE,
                false, false)));
        table.addCell(facture(cellMontant(PdfFormats.formatMontant(reste),
                reste.signum() > 0 ? F_ROUGE : F_TD, FOND_FACTURE, false, false)));
        table.addCell(facture(cellStatut(statutFacture(montant, paye))));
        table.addCell(facture(cellTd("", F_TD, FOND_FACTURE, false)));
    }

    private static void ligneReglement(PdfPTable table,
                                       FactureValideeFicheResponse.PaiementFicheItem p) {
        // Seule la date est décalée : les autres colonnes restent alignées sur leur en-tête
        table.addCell(cellTd(date(p.datePaiement()), F_REG_TXT, null, false, 14f));
        table.addCell(cellTd(PdfFormats.valeur(p.referencePaiement()), F_REG_TXT, null, false));
        table.addCell(cellTd("Règlement", F_REGL, PdfTheme.VERT_PALE, false));
        table.addCell(cellTd(detailsModePaiement(p), F_REG_DETAIL, null, false));
        table.addCell(cellMontant("", F_REG_TXT, null, false, false));
        table.addCell(cellMontant(PdfFormats.formatMontant(p.montantPaye()), F_REG_MONTANT, null,
                false, false));
        table.addCell(cellMontant("", F_REG_TXT, null, false, false));
        PdfPCell encaisse = cellTd("Encaissé", F_REGL, null, false);
        encaisse.setHorizontalAlignment(Element.ALIGN_CENTER);
        table.addCell(encaisse);
        table.addCell(cellTd(
                p.commentaire() != null && !p.commentaire().isBlank()
                        ? p.commentaire().trim() : "", F_REG_TXT, null, false));
    }

    /** Mode + référence virement / n° chèque + banque, en plusieurs lignes lisibles. */
    private static String detailsModePaiement(FactureValideeFicheResponse.PaiementFicheItem p) {
        StringBuilder sb = new StringBuilder(
                p.libelleMode() != null && !p.libelleMode().isBlank() ? p.libelleMode() : "—");
        String code = p.codeMode();
        if (code != null && code.equalsIgnoreCase("VIREMENT")) {

            if (p.banque() != null && !p.banque().isBlank()) {
                sb.append(" : ").append(p.banque().trim());
            }

            if (p.referenceVirement() != null && !p.referenceVirement().isBlank()) {
                sb.append("\nRéf : ").append(p.referenceVirement().trim());
            }
        } else if (code != null && code.equalsIgnoreCase("CHEQUE")) {
            if (p.banque() != null && !p.banque().isBlank()) {
                sb.append(" : ").append(p.banque().trim());
            }

            if (p.numeroCheque() != null && !p.numeroCheque().isBlank()) {
                sb.append("\nChèque n° ").append(p.numeroCheque().trim());
            }

        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Helpers cellules / en-tête
    // ------------------------------------------------------------------

    private static String date(LocalDate d) {
        return d != null ? d.format(DATE_FMT) : "—";
    }

    private static void th(PdfPTable table, String texte, int alignement) {
        PdfPCell c = new PdfPCell(new Phrase(texte, F_TH));
        c.setBackgroundColor(PdfTheme.PRIMAIRE);
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderColor(PdfTheme.VERT_MARQUE);
        c.setBorderWidthBottom(1.5f);
        c.setPaddingTop(7);
        c.setPaddingBottom(7);
        c.setPaddingLeft(6);
        c.setPaddingRight(6);
        c.setHorizontalAlignment(alignement);
        c.setVerticalAlignment(Element.ALIGN_MIDDLE);
        table.addCell(c);
    }

    /** Met en évidence une ligne de facture : filet de séparation en haut, pas de filet bas. */
    private static PdfPCell facture(PdfPCell c) {
        c.setBorder(Rectangle.TOP);
        c.setBorderColor(BORDURE_FORTE);
        c.setBorderWidthTop(0.8f);
        c.setBorderWidthBottom(0f);
        c.setPaddingTop(5);
        c.setPaddingBottom(5);
        return c;
    }

    /** Bandeau de total : fond teinté, filet épais en haut, marges plus généreuses. */
    private static PdfPCell bandeauTotal(PdfPCell c) {
        c.setBackgroundColor(FOND_TOTAL);
        c.setBorder(Rectangle.TOP);
        c.setBorderColor(PdfTheme.PRIMAIRE);
        c.setBorderWidthTop(1.2f);
        c.setPaddingTop(7);
        c.setPaddingBottom(7);
        return c;
    }

    /** Pastille d'état de paiement : texte et fond colorés selon le statut. */
    private static PdfPCell cellStatut(String statut) {
        Font police;
        Color fond;
        switch (statut) {
            case "Soldée" -> {
                police = F_ST_OK;
                fond = FOND_OK;
            }
            case "Partielle" -> {
                police = F_ST_PARTIEL;
                fond = FOND_PARTIEL;
            }
            case "Impayée" -> {
                police = F_ST_IMPAYE;
                fond = FOND_IMPAYE;
            }
            default -> {
                police = F_TD;
                fond = FOND_FACTURE;
            }
        }
        PdfPCell c = cellTd(statut, police, fond, false);
        c.setHorizontalAlignment(Element.ALIGN_CENTER);
        return c;
    }

    /** Cellule de corps ; les retours à la ligne dans le texte sont honorés (désignation multi-lignes). */
    private static PdfPCell cellTd(String texte, Font police, Color fond,
                                   boolean total, float indentGauche) {
        Paragraph p = paragrapheMultiline(texte, police);
        PdfPCell c = new PdfPCell(p);
        if (fond != null) {
            c.setBackgroundColor(fond);
        }
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderColor(PdfTheme.GRIS_BORDURE);
        c.setBorderWidthBottom(0.5f);
        c.setPaddingTop(4);
        c.setPaddingBottom(4);
        c.setPaddingLeft(6 + indentGauche);
        c.setPaddingRight(6);
        c.setVerticalAlignment(Element.ALIGN_TOP);
        if (total) {
            c.setBorder(Rectangle.NO_BORDER);
        }
        return c;
    }

    private static PdfPCell cellTd(String texte, Font police, Color fond, boolean total) {
        return cellTd(texte, police, fond, total, 0f);
    }

    private static PdfPCell cellMontant(String texte, Font police, Color fond,
                                        boolean total, boolean top) {
        PdfPCell c = cellTd(texte, police, fond, total);
        c.setHorizontalAlignment(Element.ALIGN_RIGHT);
        if (top) {
            c.setBorder(Rectangle.TOP);
            c.setBorderColor(PdfTheme.PRIMAIRE);
            c.setBorderWidthTop(1.2f);
            c.setPaddingTop(6);
        }
        return c;
    }

    /** Texte multi-lignes en Paragraph : préserve les sauts de ligne (désignation par service). */
    private static Paragraph paragrapheMultiline(String texte, Font police) {
        Paragraph p = new Paragraph();
        p.setLeading(police.getSize() * 1.4f);
        String[] lignes = texte != null ? texte.split("\n", -1) : new String[]{"—"};
        for (int i = 0; i < lignes.length; i++) {
            p.add(new com.lowagie.text.Chunk(lignes[i], police));
            if (i < lignes.length - 1) {
                p.add(com.lowagie.text.Chunk.NEWLINE);
            }
        }
        return p;
    }
}