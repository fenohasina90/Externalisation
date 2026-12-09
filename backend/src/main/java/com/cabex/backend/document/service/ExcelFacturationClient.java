package com.cabex.backend.document.service;

import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.facture.dto.FactureValideeFicheResponse;
import com.cabex.backend.facture.dto.ObjetLigne;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Export Excel de l'onglet « Facturation » de la fiche client.
 *
 * <p>Design : logo CABEX, bande de titre (filets verts), bandeau de synthèse
 * (période, totaux, nombre de factures), tableau en vert CABEX où chaque facture
 * est mise en évidence (fond teinté + filet) et ses règlements sont rendus en
 * dessous, plus discrets. Bloc signatures en bas de page.</p>
 *
 * <p>Tous les styles et polices sont créés une seule fois par classeur
 * (voir {@link Styles}) au lieu d'être recréés cellule par cellule.</p>
 */
final class ExcelFacturationClient {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String FORMAT_NOMBRE = "#,##0\" Ar\"";
    /** Comme FORMAT_NOMBRE, mais un montant nul s'affiche « – » (tableau plus aéré). */
    private static final String FORMAT_TIRET = "#,##0\" Ar\";-#,##0\" Ar\";\"–\"";

    private static final XSSFColor COULEUR_VERT_FONCE = rgb(0x1F, 0x62, 0x0E);
    private static final XSSFColor COULEUR_VERT_MARQUE = rgb(0x57, 0xCB, 0x00);
    private static final XSSFColor COULEUR_VERT_PALE = rgb(0xE9, 0xF5, 0xDC);
    private static final XSSFColor COULEUR_GRIS_TEXTE = rgb(0x62, 0x6E, 0x5E);
    private static final XSSFColor COULEUR_GRIS_BORDURE = rgb(0xCF, 0xDC, 0xC6);
    private static final XSSFColor COULEUR_ROUGE = rgb(0xDC, 0x26, 0x26);
    private static final XSSFColor COULEUR_AMBRE = rgb(0xB4, 0x53, 0x09);
    private static final XSSFColor COULEUR_VERT_OK = rgb(0x1F, 0x6B, 0x3F);
    private static final XSSFColor COULEUR_BLANC = rgb(0xFF, 0xFF, 0xFF);
    private static final XSSFColor COULEUR_TEXTE_INDEX = rgb(0x14, 0x28, 0x1D);

    // Nouvelles teintes
    private static final XSSFColor FOND_FACTURE = rgb(0xF4, 0xF9, 0xEF);
    private static final XSSFColor FOND_CARTE = rgb(0xF1, 0xF6, 0xEC);
    private static final XSSFColor FOND_OK = rgb(0xE3, 0xF2, 0xE8);
    private static final XSSFColor FOND_PARTIEL = rgb(0xFF, 0xF1, 0xD6);
    private static final XSSFColor FOND_IMPAYE = rgb(0xFB, 0xE4, 0xE2);
    private static final XSSFColor BORDURE_FORTE = rgb(0x9D, 0xB8, 0x8A);
    private static final XSSFColor GRIS_REGLEMENT = rgb(0x4A, 0x4A, 0x4A);
    private static final XSSFColor ROUGE_CLAIR = rgb(0xFF, 0xB4, 0xB4);

    /** Largeurs approximatives (en caractères) pour estimer la hauteur des lignes à retour automatique. */
    private static final int LARGEUR_DESIGNATION = 46;
    private static final int LARGEUR_OBSERVATION = 34;

    private ExcelFacturationClient() {
    }

    static byte[] generer(Societe societe,
                          List<FactureValideeFicheResponse> fiches,
                          LocalDate debut, LocalDate fin, String ordre, String recherche) {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            boolean asc = "ASC".equalsIgnoreCase(ordre);
            List<FactureValideeFicheResponse> liste = filtrer(fiches, debut, fin, asc, recherche);
            String client = societe != null && societe.getNomSociete() != null
                    ? societe.getNomSociete() : "—";
            int idClient = societe != null && societe.getId() != null ? societe.getId() : 0;

            Styles st = new Styles(wb);

            XSSFSheet sheet = wb.createSheet("Facturation");
            sheet.setDisplayGridlines(false);
            sheet.setTabColor(COULEUR_VERT_FONCE);
            sheet.setHorizontallyCenter(true);
            sheet.setFitToPage(true);
            colonnes(sheet);
            feuilleImpression(sheet);

            int ligne = ecrireEntete(sheet, st, 0, client, idClient);
            ligne = ecrireSynthese(sheet, st, ligne, liste, debut, fin);
            int ligneHeader = ecrireHeader(sheet, st, ligne);
            int courant = ligneHeader + 1;
            for (FactureValideeFicheResponse fiche : liste) {
                courant = ecrireFacture(sheet, st, courant, fiche);
                for (FactureValideeFicheResponse.PaiementFicheItem p : fiche.paiements()) {
                    courant = ecrireReglement(sheet, st, courant, p);
                }
            }
            courant = ecrireTotaux(sheet, st, courant, liste);
            ecrireSignatures(sheet, st, courant + 2);
            ecrireNoteCabinet(sheet, st, courant + 8);

            // Seule la ligne d'en-tête du tableau est répétée à l'impression (et non le logo).
            sheet.setRepeatingRows(CellRangeAddress.valueOf(ligneHeader + ":" + ligneHeader));
            sheet.createFreezePane(0, ligneHeader + 1);
            wb.setPrintArea(0, 0, 8, 0, courant + 9);

            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Erreur de génération de l'Excel de facturation client", e);
        }
    }

    private static XSSFColor rgb(int r, int g, int b) {
        return new XSSFColor(new byte[]{(byte) r, (byte) g, (byte) b}, null);
    }

    /** Couleurs du préfixe de type dans la désignation (Prestation / Débours / Abonnement). */
    private static XSSFColor couleurPourTypeObjet(String type) {
        return switch (type != null ? type : "") {
            case "PRESTATION" -> rgb(0x1E, 0x4F, 0x8F);
            case "DEBOURS" -> rgb(0x8A, 0x52, 0x00);
            case "ABONNEMENT_MENSUEL" -> rgb(0x1F, 0x6B, 0x3F);
            default -> COULEUR_TEXTE_INDEX;
        };
    }

    // ==================================================================
    // Styles et polices : créés une seule fois par classeur
    // ==================================================================

    private static final class Styles {
        private final XSSFWorkbook wb;
        private final Map<String, XSSFFont> polices = new HashMap<>();
        private final Map<String, XSSFCellStyle> styles = new HashMap<>();
        final short fmtNombre;
        final short fmtTiret;

        Styles(XSSFWorkbook wb) {
            this.wb = wb;
            org.apache.poi.ss.usermodel.DataFormat df = wb.createDataFormat();
            this.fmtNombre = df.getFormat(FORMAT_NOMBRE);
            this.fmtTiret = df.getFormat(FORMAT_TIRET);
        }

        XSSFFont police(int taille, boolean gras, boolean italique, XSSFColor couleur) {
            String cle = taille + "|" + gras + "|" + italique + "|"
                    + (couleur != null ? couleur.getARGBHex() : "-");
            return polices.computeIfAbsent(cle, k -> {
                XSSFFont f = wb.createFont();
                f.setFontName("Calibri");
                f.setFontHeightInPoints((short) taille);
                f.setBold(gras);
                f.setItalic(italique);
                if (couleur != null) {
                    f.setColor(couleur);
                }
                return f;
            });
        }

        XSSFCellStyle style(String cle, Consumer<XSSFCellStyle> init) {
            return styles.computeIfAbsent(cle, k -> {
                XSSFCellStyle cs = wb.createCellStyle();
                init.accept(cs);
                return cs;
            });
        }

        /**
         * Style d'une cellule du corps du tableau. Les séparations sont uniquement
         * des filets du haut : fort pour une facture, très léger pour un règlement.
         */
        XSSFCellStyle corps(String cle, XSSFFont f, XSSFColor fond, HorizontalAlignment h,
                            int indent, boolean wrap, Short fmt, boolean facture) {
            return style(cle, cs -> {
                cs.setFont(f);
                cs.setVerticalAlignment(VerticalAlignment.TOP);
                cs.setAlignment(h);
                cs.setIndention((short) indent);
                cs.setWrapText(wrap);
                if (fmt != null) {
                    cs.setDataFormat(fmt);
                }
                if (fond != null) {
                    cs.setFillForegroundColor(fond);
                    cs.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                }
                cs.setBorderTop(facture ? BorderStyle.THIN : BorderStyle.HAIR);
                cs.setTopBorderColor(facture ? BORDURE_FORTE : COULEUR_GRIS_BORDURE);
            });
        }

        XSSFCellStyle entete(int col) {
            HorizontalAlignment h = col >= 4 && col <= 6 ? HorizontalAlignment.RIGHT
                    : col == 7 ? HorizontalAlignment.CENTER : HorizontalAlignment.LEFT;
            return style("entete|" + h, cs -> {
                cs.setFont(police(9, true, false, COULEUR_BLANC));
                cs.setFillForegroundColor(COULEUR_VERT_FONCE);
                cs.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                cs.setVerticalAlignment(VerticalAlignment.CENTER);
                cs.setAlignment(h);
                cs.setIndention((short) (h == HorizontalAlignment.CENTER ? 0 : 1));
                cs.setWrapText(true);
                cs.setBorderBottom(BorderStyle.MEDIUM);
                cs.setBottomBorderColor(COULEUR_VERT_MARQUE);
            });
        }

        /** Cellule du bandeau de synthèse : fond pâle, filet de couleur en haut (ligne du libellé). */
        XSSFCellStyle carte(String cle, XSSFFont f, XSSFColor accent, boolean premier, Short fmt) {
            return style(cle, cs -> {
                cs.setFont(f);
                cs.setFillForegroundColor(FOND_CARTE);
                cs.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                cs.setVerticalAlignment(VerticalAlignment.CENTER);
                cs.setAlignment(HorizontalAlignment.LEFT);
                cs.setIndention((short) 1);
                if (fmt != null) {
                    cs.setDataFormat(fmt);
                }
                if (accent != null) {
                    cs.setBorderTop(BorderStyle.MEDIUM);
                    cs.setTopBorderColor(accent);
                }
                if (premier) {
                    cs.setBorderLeft(BorderStyle.THICK);
                    cs.setLeftBorderColor(COULEUR_BLANC);
                }
            });
        }

        XSSFCellStyle total(String cle, XSSFColor couleur, HorizontalAlignment h, Short fmt) {
            return style(cle, cs -> {
                cs.setFont(police(11, true, false, couleur));
                cs.setFillForegroundColor(COULEUR_VERT_FONCE);
                cs.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                cs.setVerticalAlignment(VerticalAlignment.CENTER);
                cs.setAlignment(h);
                cs.setIndention((short) 1);
                if (fmt != null) {
                    cs.setDataFormat(fmt);
                }
                cs.setBorderTop(BorderStyle.MEDIUM);
                cs.setTopBorderColor(COULEUR_TEXTE_INDEX);
            });
        }

        XSSFCellStyle remplissage(XSSFColor couleur) {
            return style("remplissage|" + couleur.getARGBHex(), cs -> {
                cs.setFillForegroundColor(couleur);
                cs.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            });
        }

        XSSFCellStyle texte(String cle, XSSFFont f, HorizontalAlignment h) {
            return style(cle, cs -> {
                cs.setFont(f);
                cs.setAlignment(h);
                cs.setVerticalAlignment(VerticalAlignment.CENTER);
            });
        }
    }

    // ==================================================================
    // Bloc de filtrage (mêmes règles que le frontend)
    // ==================================================================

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

    /**
     * Toutes les factures validées du client, triées par date (filtre sur chaque
     * facture, recherche sur réf. facture / demande / paiement / désignation).
     */
    private static List<FactureValideeFicheResponse> filtrer(List<FactureValideeFicheResponse> fiches,
                                                             LocalDate debut, LocalDate fin, boolean asc,
                                                             String recherche) {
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

    private static String dateTexte(LocalDate d) {
        return d != null ? DATE_FMT.format(d) : "—";
    }

    private static String periode(LocalDate debut, LocalDate fin) {
        if (debut == null && fin == null) {
            return "Toutes les dates";
        }
        if (debut != null && fin != null) {
            return "Du " + dateTexte(debut) + " au " + dateTexte(fin);
        }
        return debut != null ? "À partir du " + dateTexte(debut) : "Jusqu'au " + dateTexte(fin);
    }

    /** Totaux {facturé, encaissé, reste à payer} sur les factures affichées. */
    private static BigDecimal[] totaux(List<FactureValideeFicheResponse> liste) {
        BigDecimal facture = BigDecimal.ZERO;
        BigDecimal paye = BigDecimal.ZERO;
        for (FactureValideeFicheResponse f : liste) {
            facture = facture.add(nullToZero(f.montant()));
            paye = paye.add(nullToZero(f.montantPaye()));
        }
        return new BigDecimal[]{facture, paye, facture.subtract(paye).max(BigDecimal.ZERO)};
    }

    private static String prefixObjet(String type) {
        return switch (type != null ? type : "") {
            case "PRESTATION" -> "Prestation";
            case "DEBOURS" -> "Débours";
            case "ABONNEMENT_MENSUEL" -> "Abonnement";
            default -> type != null ? type : "—";
        };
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
    // Estimation de hauteur (Excel n'ajuste pas seul une hauteur fixée)
    // ------------------------------------------------------------------

    private static int lignesEstimees(String texte, int largeur) {
        if (texte == null || texte.isEmpty()) {
            return 1;
        }
        int total = 0;
        for (String l : texte.split("\n", -1)) {
            total += Math.max(1, (int) Math.ceil(l.length() / (double) largeur));
        }
        return total;
    }

    private static int lignesDesignation(FactureValideeFicheResponse f) {
        List<ObjetLigne> objets = f.objets();
        if (objets == null || objets.isEmpty()) {
            return lignesEstimees(f.objet(), LARGEUR_DESIGNATION);
        }
        int total = 0;
        for (ObjetLigne o : objets) {
            String ligne = prefixObjet(o.type()) + " : " + (o.libelle() != null ? o.libelle() : "—");
            total += lignesEstimees(ligne, LARGEUR_DESIGNATION);
        }
        return total;
    }

    private static float hauteur(int lignes, float parLigne, float marge, float min) {
        return Math.min(409f, Math.max(min, parLigne * lignes + marge));
    }

    /** Cellule désignation : chaque ligne de service, préfixe coloré selon le type. */
    private static void setCellDesigRiche(Row row, int col, FactureValideeFicheResponse f, Styles st) {
        Cell c = row.createCell(col);
        XSSFFont fTexte = st.police(10, false, false, COULEUR_TEXTE_INDEX);
        XSSFRichTextString rt = new XSSFRichTextString();
        List<ObjetLigne> objets = f.objets();
        if (objets == null || objets.isEmpty()) {
            rt.append(f.objet() != null && !f.objet().isBlank() ? f.objet() : "—", fTexte);
        } else {
            boolean premier = true;
            for (ObjetLigne o : objets) {
                if (!premier) {
                    rt.append("\n", fTexte);
                }
                premier = false;
                rt.append(prefixObjet(o.type()) + " : ",
                        st.police(10, true, false, couleurPourTypeObjet(o.type())));
                rt.append(o.libelle() != null ? o.libelle() : "—", fTexte);
            }
        }
        c.setCellValue(rt);
        c.setCellStyle(st.corps("f|desig", fTexte, FOND_FACTURE, HorizontalAlignment.LEFT,
                1, true, null, true));
    }

    // ==================================================================
    // Feuille : colonnes et mise en page
    // ==================================================================

    private static void colonnes(XSSFSheet sheet) {
        sheet.setColumnWidth(0, 16 * 256);
        sheet.setColumnWidth(1, 21 * 256);
        sheet.setColumnWidth(2, 17 * 256);
        sheet.setColumnWidth(3, 46 * 256);
        sheet.setColumnWidth(4, 19 * 256);
        sheet.setColumnWidth(5, 19 * 256);
        sheet.setColumnWidth(6, 19 * 256);
        sheet.setColumnWidth(7, 19 * 256);
        sheet.setColumnWidth(8, 34 * 256);
    }

    private static void feuilleImpression(XSSFSheet sheet) {
        sheet.setHorizontallyCenter(true);
        sheet.setFitToPage(true);
        org.apache.poi.xssf.usermodel.XSSFPrintSetup printSetup =
                (org.apache.poi.xssf.usermodel.XSSFPrintSetup) sheet.getPrintSetup();
        printSetup.setPaperSize(PrintSetup.A4_PAPERSIZE);
        printSetup.setOrientation(org.apache.poi.ss.usermodel.PrintOrientation.LANDSCAPE);
        printSetup.setFitWidth((short) 1);
        printSetup.setFitHeight((short) 0);
        printSetup.setLeftMargin(0.35);
        printSetup.setRightMargin(0.35);
        printSetup.setTopMargin(0.45);
        printSetup.setBottomMargin(0.45);
        printSetup.setHeaderMargin(0.22);
        printSetup.setFooterMargin(0.22);
        sheet.getHeader().setLeft("CABINET EXCELLENT");
        sheet.getHeader().setCenter("Facturation du client");
        sheet.getHeader().setRight("&D");
        sheet.getFooter().setLeft(
                "CABINET EXCELLENT · LOT II P 154 JC AVARADOHA, Antananarivo 101, Madagascar · accueil.cabex@gmail.com");
        sheet.getFooter().setCenter("");
        sheet.getFooter().setRight("Page &P sur &N");
    }

    // ==================================================================
    // En-tête CABEX : logo + bande de titre
    // ==================================================================

    private static int ecrireEntete(XSSFSheet sheet, Styles st, int ligne, String client, int idClient) {
        XSSFWorkbook wb = sheet.getWorkbook();

        // Bande verte super-fine en haut
        Row strip = sheet.createRow(ligne);
        strip.setHeightInPoints(4f);
        for (int i = 0; i <= 8; i++) {
            strip.createCell(i).setCellStyle(st.remplissage(COULEUR_VERT_MARQUE));
        }
        sheet.createRow(ligne + 1).setHeightInPoints(6f);

        // Zone logo + titre sur 3 lignes
        Row labelRow = sheet.createRow(ligne + 2);
        labelRow.setHeightInPoints(16f);
        Row titreRow = sheet.createRow(ligne + 3);
        titreRow.setHeightInPoints(30f);
        Row codeRow = sheet.createRow(ligne + 4);
        codeRow.setHeightInPoints(20f);

        // Logo CABEX
        try (InputStream in = ExcelFacturationClient.class.getResourceAsStream(
                "/static/logo-cabinet-excellent.jpg")) {
            if (in != null) {
                byte[] bytes = in.readAllBytes();
                int pictureIdx = wb.addPicture(bytes, Workbook.PICTURE_TYPE_JPEG);
                org.apache.poi.ss.usermodel.CreationHelper helper = wb.getCreationHelper();
                org.apache.poi.ss.usermodel.Drawing<?> drawing = sheet.createDrawingPatriarch();
                org.apache.poi.ss.usermodel.ClientAnchor anchor = helper.createClientAnchor();
                anchor.setCol1(0);
                anchor.setRow1(ligne + 1);
                anchor.setCol2(2);
                anchor.setRow2(ligne + 5);
                anchor.setAnchorType(
                        org.apache.poi.ss.usermodel.ClientAnchor.AnchorType.MOVE_AND_RESIZE);
                drawing.createPicture(anchor, pictureIdx);
            }
        } catch (Exception ignored) {
            // Logo ignoré si le placement échoue — reste un fichier fonctionnel.
        }

        // Ligne « FACTURATION DU CLIENT »
        Cell label = labelRow.createCell(3);
        label.setCellValue("F A C T U R A T I O N   D U   C L I E N T");
        label.setCellStyle(st.texte("entete|label", st.police(9, true, false, COULEUR_GRIS_TEXTE),
                HorizontalAlignment.LEFT));

        // Nom du client (grand, vert foncé CABEX)
        Cell nom = titreRow.createCell(3);
        nom.setCellValue(client);
        nom.setCellStyle(st.texte("entete|nom", st.police(22, true, false, COULEUR_VERT_FONCE),
                HorizontalAlignment.LEFT));

        // Code CLI + date de génération
        Cell code = codeRow.createCell(3);
        code.setCellValue("CLI-" + String.format("%04d", idClient)
                + "   ·   Généré le " + DATE_FMT.format(LocalDate.now()));
        code.setCellStyle(st.texte("entete|code", st.police(9, false, true, COULEUR_GRIS_TEXTE),
                HorizontalAlignment.LEFT));

        // Filet vert sous l'en-tête
        int sepRow = ligne + 5;
        Row sep = sheet.createRow(sepRow);
        sep.setHeightInPoints(3f);
        for (int i = 0; i <= 8; i++) {
            sep.createCell(i).setCellStyle(st.remplissage(COULEUR_VERT_FONCE));
        }
        return sepRow + 1;
    }

    // ==================================================================
    // Bandeau de synthèse
    // ==================================================================

    private static int ecrireSynthese(XSSFSheet sheet, Styles st, int ligne,
                                      List<FactureValideeFicheResponse> liste,
                                      LocalDate debut, LocalDate fin) {
        BigDecimal[] t = totaux(liste);
        boolean impaye = t[2].signum() > 0;

        sheet.createRow(ligne).setHeightInPoints(8f);
        Row rLabel = sheet.createRow(ligne + 1);
        rLabel.setHeightInPoints(16f);
        Row rValeur = sheet.createRow(ligne + 2);
        rValeur.setHeightInPoints(28f);

        carte(sheet, st, rLabel, rValeur, "periode", 0, 2, "PÉRIODE", periode(debut, fin),
                COULEUR_VERT_FONCE, COULEUR_TEXTE_INDEX);
        carte(sheet, st, rLabel, rValeur, "facture", 3, 3, "TOTAL FACTURÉ", t[0],
                COULEUR_VERT_FONCE, COULEUR_TEXTE_INDEX);
        carte(sheet, st, rLabel, rValeur, "encaisse", 4, 5, "TOTAL ENCAISSÉ", t[1],
                COULEUR_VERT_OK, COULEUR_VERT_OK);
        carte(sheet, st, rLabel, rValeur, "reste", 6, 7, "RESTE À PAYER", t[2],
                impaye ? COULEUR_ROUGE : COULEUR_VERT_OK,
                impaye ? COULEUR_ROUGE : COULEUR_VERT_OK);
        carte(sheet, st, rLabel, rValeur, "nombre", 8, 8, "NOMBRE DE FACTURES", liste.size(),
                COULEUR_VERT_FONCE, COULEUR_TEXTE_INDEX);

        sheet.createRow(ligne + 3).setHeightInPoints(10f);
        return ligne + 4;
    }

    /** Une « carte » du bandeau : libellé (ligne 1) et valeur (ligne 2), fusionnés sur c1..c2. */
    private static void carte(XSSFSheet sheet, Styles st, Row rLabel, Row rValeur, String nom,
                              int c1, int c2, String label, Object valeur,
                              XSSFColor accent, XSSFColor couleurValeur) {
        boolean nombre = valeur instanceof Number;
        Short fmt = valeur instanceof BigDecimal ? Short.valueOf(st.fmtNombre) : null;
        XSSFFont fLabel = st.police(8, true, false, COULEUR_GRIS_TEXTE);
        XSSFFont fValeur = st.police(nombre ? 14 : 12, true, false, couleurValeur);

        for (int c = c1; c <= c2; c++) {
            boolean premier = c == c1;
            rLabel.createCell(c).setCellStyle(
                    st.carte("cl|" + nom + "|" + premier, fLabel, accent, premier, null));
            rValeur.createCell(c).setCellStyle(
                    st.carte("cv|" + nom + "|" + premier, fValeur, null, premier, fmt));
        }
        rLabel.getCell(c1).setCellValue(label);
        Cell v = rValeur.getCell(c1);
        if (nombre) {
            v.setCellValue(((Number) valeur).doubleValue());
        } else {
            v.setCellValue(String.valueOf(valeur));
        }
        if (c2 > c1) {
            sheet.addMergedRegion(new CellRangeAddress(rLabel.getRowNum(), rLabel.getRowNum(), c1, c2));
            sheet.addMergedRegion(new CellRangeAddress(rValeur.getRowNum(), rValeur.getRowNum(), c1, c2));
        }
    }

    private static int ecrireHeader(XSSFSheet sheet, Styles st, int ligne) {
        Row header = sheet.createRow(ligne);
        header.setHeightInPoints(32f);
        String[] entetes = {"DATE FACTURE", "RÉFÉRENCE FACTURE", "TYPE", "DÉSIGNATION",
                "MONTANT FACTURÉ", "MONTANT ENCAISSÉ", "MONTANT IMPAYÉ",
                "ÉTAT DE PAIEMENT", "OBSERVATION"};
        for (int i = 0; i < entetes.length; i++) {
            Cell c = header.createCell(i);
            c.setCellValue(entetes[i]);
            c.setCellStyle(st.entete(i));
        }
        return ligne + 1;
    }

    // ==================================================================
    // Lignes du tableau
    // ==================================================================

    private static int ecrireFacture(XSSFSheet sheet, Styles st, int ligne,
                                     FactureValideeFicheResponse fiche) {
        BigDecimal montant = nullToZero(fiche.montant());
        BigDecimal paye = nullToZero(fiche.montantPaye());
        BigDecimal reste = nullToZero(fiche.resteAPayer());

        Row row = sheet.createRow(ligne);
        row.setHeightInPoints(hauteur(lignesDesignation(fiche), 13.5f, 8f, 22f));

        XSSFFont fTexte = st.police(10, false, false, COULEUR_TEXTE_INDEX);
        XSSFFont fGras = st.police(10, true, false, COULEUR_TEXTE_INDEX);
        XSSFFont fRouge = st.police(10, true, false, COULEUR_ROUGE);
        XSSFFont fTag = st.police(9, true, false, COULEUR_VERT_FONCE);
        Short tiret = st.fmtTiret;
        HorizontalAlignment g = HorizontalAlignment.LEFT;
        HorizontalAlignment d = HorizontalAlignment.RIGHT;

        setCell(row, 0, dateTexte(fiche.dateFactureValidee()),
                st.corps("f|texte", fTexte, FOND_FACTURE, g, 1, false, null, true));
        setCell(row, 1, fiche.referenceFactureValidee(),
                st.corps("f|gras", fGras, FOND_FACTURE, g, 1, false, null, true));
        setCell(row, 2, "Facture",
                st.corps("f|tag", fTag, COULEUR_VERT_PALE, HorizontalAlignment.CENTER, 0, false, null, true));
        setCellDesigRiche(row, 3, fiche, st);
        setChiffre(row, 4, montant,
                st.corps("f|facture", fGras, FOND_FACTURE, d, 1, false, tiret, true));
        setChiffre(row, 5, paye,
                st.corps("f|encaisse", fTexte, FOND_FACTURE, d, 1, false, tiret, true));
        setChiffre(row, 6, reste, reste.signum() > 0
                ? st.corps("f|reste|rouge", fRouge, FOND_FACTURE, d, 1, false, tiret, true)
                : st.corps("f|reste|zero", fTexte, FOND_FACTURE, d, 1, false, tiret, true));
        setCell(row, 7, statutFacture(montant, paye), styleStatut(st, statutFacture(montant, paye)));
        setCell(row, 8, "", st.corps("f|texte", fTexte, FOND_FACTURE, g, 1, false, null, true));
        return ligne + 1;
    }

    /** Pastille d'état de paiement : texte et fond colorés selon le statut. */
    private static XSSFCellStyle styleStatut(Styles st, String statut) {
        XSSFColor couleur;
        XSSFColor fond;
        switch (statut) {
            case "Soldée" -> {
                couleur = COULEUR_VERT_OK;
                fond = FOND_OK;
            }
            case "Partielle" -> {
                couleur = COULEUR_AMBRE;
                fond = FOND_PARTIEL;
            }
            case "Impayée" -> {
                couleur = COULEUR_ROUGE;
                fond = FOND_IMPAYE;
            }
            default -> {
                couleur = COULEUR_GRIS_TEXTE;
                fond = FOND_FACTURE;
            }
        }
        return st.corps("statut|" + statut, st.police(9, true, false, couleur), fond,
                HorizontalAlignment.CENTER, 0, false, null, true);
    }

    /** Mode + référence virement / n° chèque + banque, sur plusieurs lignes. */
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

    private static int ecrireReglement(XSSFSheet sheet, Styles st, int ligne,
                                       FactureValideeFicheResponse.PaiementFicheItem p) {
        Row row = sheet.createRow(ligne);
        String details = detailsModePaiement(p);
        String obs = p.commentaire() != null && !p.commentaire().isBlank() ? p.commentaire().trim() : "";
        int lignes = Math.max(lignesEstimees(details, LARGEUR_DESIGNATION),
                lignesEstimees(obs, LARGEUR_OBSERVATION));
        row.setHeightInPoints(hauteur(lignes, 12.5f, 7f, 20f));

        XSSFFont fReg = st.police(9, false, false, GRIS_REGLEMENT);
        XSSFFont fRegGras = st.police(9, true, false, GRIS_REGLEMENT);
        XSSFFont fRegVert = st.police(9, true, false, COULEUR_VERT_OK);
        Short nombre = st.fmtNombre;
        HorizontalAlignment g = HorizontalAlignment.LEFT;
        HorizontalAlignment d = HorizontalAlignment.RIGHT;
        HorizontalAlignment c = HorizontalAlignment.CENTER;

        // Seule la date est décalée : les autres colonnes restent alignées sur leur en-tête
        setCell(row, 0, dateTexte(p.datePaiement()), st.corps("r|date", fReg, null, g, 3, false, null, false));
        setCell(row, 1, p.referencePaiement(), st.corps("r|texte", fReg, null, g, 1, false, null, false));
        setCell(row, 2, "Règlement", st.corps("r|tag", fRegVert, COULEUR_VERT_PALE, c, 0, false, null, false));
        setCell(row, 3, details, st.corps("r|details", fRegGras, null, g, 1, true, null, false));
        setCell(row, 4, "", st.corps("r|nombre", fReg, null, d, 1, false, nombre, false));
        setChiffre(row, 5, p.montantPaye() != null ? p.montantPaye() : BigDecimal.ZERO,
                st.corps("r|encaisse", fRegVert, null, d, 1, false, nombre, false));
        setCell(row, 6, "", st.corps("r|nombre", fReg, null, d, 1, false, nombre, false));
        setCell(row, 7, "Encaissé", st.corps("r|etat", fRegVert, null, c, 0, false, null, false));
        setCell(row, 8, obs, st.corps("r|obs", fReg, null, g, 1, true, null, false));
        return ligne + 1;
    }

    // ==================================================================
    // Totaux + signatures + note CABEX
    // ==================================================================

    private static int ecrireTotaux(XSSFSheet sheet, Styles st, int ligne,
                                    List<FactureValideeFicheResponse> liste) {
        BigDecimal[] t = totaux(liste);

        Row row = sheet.createRow(ligne);
        row.setHeightInPoints(26f);

        XSSFCellStyle label = st.total("tot|label", COULEUR_BLANC, HorizontalAlignment.LEFT, null);
        XSSFCellStyle nombre = st.total("tot|nombre", COULEUR_BLANC, HorizontalAlignment.RIGHT, st.fmtNombre);
        XSSFCellStyle impaye = st.total("tot|impaye", ROUGE_CLAIR, HorizontalAlignment.RIGHT, st.fmtNombre);

        for (int c = 0; c <= 3; c++) {
            row.createCell(c).setCellStyle(label);
        }
        row.getCell(0).setCellValue("TOTAL");
        sheet.addMergedRegion(new CellRangeAddress(ligne, ligne, 0, 3));

        setChiffre(row, 4, t[0], nombre);
        setChiffre(row, 5, t[1], nombre);
        setChiffre(row, 6, t[2], impaye);
        row.createCell(7).setCellStyle(label);
        row.createCell(8).setCellStyle(label);
        return ligne + 1;
    }

    private static void ecrireSignatures(XSSFSheet sheet, Styles st, int ligne) {
        int sigRow = ligne + 1;
        Row titre = sheet.createRow(sigRow);
        titre.setHeightInPoints(20f);
        Row zone = sheet.createRow(sigRow + 1);
        zone.setHeightInPoints(70f);

        XSSFCellStyle styleTitre = st.texte("sig|label", st.police(9, false, true, COULEUR_GRIS_TEXTE),
                HorizontalAlignment.CENTER);
        XSSFCellStyle styleZone = st.style("sig|zone", cs -> {
            cs.setBorderBottom(BorderStyle.THIN);
            cs.setBottomBorderColor(rgb(0x6B, 0x72, 0x80));
        });

        String[] labels = {"Client",
                "Responsable Traitement — Dossier client",
                "Responsable Audit — Contrôleur de gestion",
                "Observation",
                "Mode paiement"};
        int[] cols = {0, 2, 4, 6, 8};
        for (int i = 0; i < labels.length; i++) {
            int col = cols[i];
            int fin = col < 8 ? col + 1 : col;
            // Le style est posé sur toutes les cellules de la fusion pour que le filet couvre toute la largeur
            for (int c = col; c <= fin; c++) {
                titre.createCell(c).setCellStyle(styleTitre);
                zone.createCell(c).setCellStyle(styleZone);
            }
            titre.getCell(col).setCellValue(labels[i]);
            if (col < 8) {
                sheet.addMergedRegion(new CellRangeAddress(sigRow, sigRow, col, col + 1));
                sheet.addMergedRegion(new CellRangeAddress(sigRow + 1, sigRow + 1, col, col + 1));
            }
        }
    }

    private static void ecrireNoteCabinet(XSSFSheet sheet, Styles st, int ligne) {
        Row row = sheet.createRow(ligne);
        row.setHeightInPoints(14f);
        XSSFCellStyle cs = st.texte("note", st.police(8, false, true, COULEUR_GRIS_TEXTE),
                HorizontalAlignment.CENTER);
        for (int c = 0; c <= 8; c++) {
            row.createCell(c).setCellStyle(cs);
        }
        row.getCell(0).setCellValue(
                "CABINET EXCELLENT · LOT II P 154 JC AVARADOHA, Antananarivo 101, Madagascar · accueil.cabex@gmail.com");
        sheet.addMergedRegion(new CellRangeAddress(ligne, ligne, 0, 8));
    }

    // ==================================================================
    // Helpers cellule
    // ==================================================================

    private static void setCell(Row row, int col, String value, CellStyle style) {
        Cell c = row.createCell(col);
        c.setCellValue(value);
        c.setCellStyle(style);
    }

    private static void setChiffre(Row row, int col, BigDecimal value, CellStyle style) {
        Cell c = row.getCell(col);
        if (c == null) {
            c = row.createCell(col);
        }
        c.setCellValue((value != null ? value : BigDecimal.ZERO).doubleValue());
        c.setCellStyle(style);
    }
}