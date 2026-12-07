package com.cabex.backend.document.service;

import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.entity.LigneService;
import com.cabex.backend.service.entity.DomaineService;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;

import java.awt.Color;

/**
 * Fiche récapitulative d'une demande d'externalisation.
 */
final class PdfRecapitulatif {

    private PdfRecapitulatif() {
    }

    static byte[] generer(DemandeService demande, List<DomaineService> domaines) {
        List<DomaineService> domainesTries = domaines != null ? domaines : List.of();
        return PdfDocument.generer(PdfDocument.MiseEnPage.FICHE, "Fiche récapitulative",
                "Récapitulatif de demande " + PdfFormats.valeur(demande.getReferenceDemande()),
                doc -> ecrire(doc, demande, domainesTries),
                "Erreur de génération du récapitulatif de demande");
    }

    private static void ecrire(Document doc, DemandeService demande, List<DomaineService> domaines) {
        // Polices légèrement réduites pour gagner en lisibilité et en place ;
        // les espacements conservent l'échelle confort d'origine.
        PdfStyleFacture st = new PdfStyleFacture(1f, 0.86f);
        PdfComposants.enteteDocument(doc, st, "FICHE", "RÉCAPITULATIVE D'EXTERNALISATION");
        bandeauReferences(doc, demande, st);
        cartesSociete(doc, demande, st);
        profilChiffre(doc, demande.getSociete(), st);
        domaine(doc, demande, domaines, st);
        services(doc, demande, st);
        delai(doc, st);
        observation(doc, demande, st);
        signatures(doc, st);
    }

    /** Lignes dans l'ordre d'insertion (id croissant). */
    private static List<LigneService> lignesTriees(DemandeService demande) {
        if (demande.getLignes() == null) {
            return List.of();
        }
        List<LigneService> lignes = new ArrayList<>(demande.getLignes());
        lignes.sort(java.util.Comparator.comparing(LigneService::getId,
                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        return lignes;
    }

    /** Identifiants des domaines des services demandés (cocher plusieurs cases si besoin). */
    private static Set<Integer> domainesDemandes(DemandeService demande) {
        Set<Integer> ids = new HashSet<>();
        for (LigneService ligne : lignesTriees(demande)) {
            if (ligne.getService() != null && ligne.getService().getDomaine() != null
                    && ligne.getService().getDomaine().getId() != null) {
                ids.add(ligne.getService().getDomaine().getId());
            }
        }
        return ids;
    }


    private static void bandeauReferences(Document doc, DemandeService demande, PdfStyleFacture st) {
        PdfPTable meta = new PdfPTable(new float[]{1.4f, 1.2f, 2.6f});
        meta.setWidthPercentage(100);
        meta.setSpacingAfter(10);
        meta.addCell(PdfComposants.faMeta(st, "N° DEMANDE",
                PdfFormats.valeur(demande.getReferenceDemande()), PdfTheme.ROUGE));
        meta.addCell(PdfComposants.faMeta(st, "DATE",
                PdfFormats.valeurDate(demande.getDateDemande()), PdfTheme.PRIMAIRE));
        meta.addCell(PdfComposants.faMeta(st, "COMMERCIAL", commercial(demande), PdfTheme.PRIMAIRE));
        doc.add(meta);
    }

    private static String commercial(DemandeService demande) {
        if (demande.getCommercial() == null) {
            return "-";
        }
        String nom = PdfFormats.valeur(demande.getCommercial().getNomCommercial());
        String immatricule = demande.getCommercial().getImmatricule();
        if (immatricule != null && !immatricule.isBlank()) {
            nom += "  ·  N° IM " + immatricule;
        }
        return nom;
    }

    private static void cartesSociete(Document doc, DemandeService demande, PdfStyleFacture st) {
        Societe societe = demande.getSociete();
        PdfPCell entreprise = PdfComposants.faCarte(st, "Entreprise", new String[][]{
                {"Société", PdfFormats.valeur(societe != null ? societe.getNomSociete() : null)},
                {"Activités", PdfFormats.valeur(societe != null ? societe.getActivite() : null)},
                {"Adresse", PdfFormats.valeur(societe != null ? societe.getAdresse() : null)},
                {"NIF / STAT / RCS", societe != null
                        ? PdfFormats.valeur(societe.getNif()) + " / " + PdfFormats.valeur(societe.getStat())
                            + " / " + PdfFormats.valeur(societe.getRcs())
                        : "- / - / -"}
        });
        PdfPCell contact = PdfComposants.faCarte(st, "Responsable & contact", new String[][]{
                {"Responsable", PdfFormats.valeur(demande.getClientResponsable() != null
                        ? demande.getClientResponsable().getNomClient() : null)},
                {"Téléphone", PdfFormats.valeur(societe != null ? societe.getContact() : null)},
                {"Mail", PdfFormats.valeur(societe != null ? societe.getEmail() : null)},
                {"Facebook", facebook(societe)}
        });
        PdfComposants.rangee(doc, 0.3f, entreprise, contact);
    }

    private static String facebook(Societe societe) {
        return societe != null && societe.getFb() != null && !societe.getFb().isBlank()
                ? societe.getFb() : "-";
    }

    private static void profilChiffre(Document doc, Societe societe, PdfStyleFacture st) {
        String duree = PdfFormats.dureeExistence(societe);
        PdfPTable profil = new PdfPTable(3);
        profil.setWidthPercentage(100);
        profil.setSpacingBefore(6);
        profil.addCell(PdfComposants.faMeta(st, "DURÉE D'EXISTENCE",
                duree.isEmpty() ? "-" : duree, PdfTheme.PRIMAIRE));
        profil.addCell(PdfComposants.faMeta(st, "PERSONNEL",
                societe != null && societe.getNombrePersonnel() != null
                        ? societe.getNombrePersonnel().toString() : "-", PdfTheme.PRIMAIRE));
        profil.addCell(PdfComposants.faMeta(st, "CHIFFRE D'AFFAIRES MENSUEL",
                societe != null && societe.getChiffreAffaireMensuel() != null
                        ? PdfFormats.formatArgent(societe.getChiffreAffaireMensuel()) : "-",
                PdfTheme.PRIMAIRE));
        doc.add(profil);
    }

    private static final Font F_CASE_COCHEE_VERTE =
            new Font(Font.ZAPFDINGBATS, 10f, Font.NORMAL, PdfTheme.VERT_TEXTE);
    private static final Font F_CASE_VIDE_GRISE =
            new Font(Font.ZAPFDINGBATS, 10f, Font.NORMAL, new Color(190, 205, 185));
    private static final Font F_DOMAINE =
            new Font(Font.HELVETICA, 9f, Font.NORMAL, PdfTheme.TEXTE);
    private static final Font F_DOMAINE_COCHE =
            new Font(Font.HELVETICA, 9f, Font.BOLD, PdfTheme.TEXTE);
    private static final Font F_DOMAINE_GRIS =
            new Font(Font.HELVETICA, 9f, Font.NORMAL, PdfTheme.GRIS_TEXTE);

    /**
     * Cases de domaine sur une ligne horizontale façon « chips typographiques » :
     * ✔ vert si cochée, ❑ gris clair sinon, libellé juxtaposé ; retour à la ligne
     * naturel si trop de domaines. Liste dynamique (tous les domaines en base) ;
     * plusieurs domaines peuvent être cochés quand plusieurs services de domaines
     * différents sont demandés.
     */
    private static void domaine(Document doc, DemandeService demande,
                                List<DomaineService> domaines, PdfStyleFacture st) {
        PdfComposants.section(doc, "Domaine");
        Set<Integer> demandes = domainesDemandes(demande);
        if (domaines.isEmpty()) {
            Paragraph p = new Paragraph(new Chunk("-", st.td));
            p.setSpacingBefore(3);
            doc.add(p);
            return;
        }
        Paragraph p = new Paragraph();
        p.setSpacingBefore(4);
        p.setSpacingAfter(6);
        p.setLeading(20f);
        for (DomaineService domaine : domaines) {
            boolean coche = demandes.contains(domaine.getId());
            p.add(new Chunk(coche ? "4" : "q",
                    coche ? F_CASE_COCHEE_VERTE : F_CASE_VIDE_GRISE));
            p.add(new Chunk("  " + PdfFormats.valeur(domaine.getNomDomaine()) + "      ",
                    coche ? F_DOMAINE_COCHE : F_DOMAINE_GRIS));
        }
        doc.add(p);
    }

    /** Type de la ligne : PRESTATION / ABONNEMENT / DEBOURS. */
    private static String typeService(LigneService ligne) {
        if (ligne.getCategorie() != null && "DEBOURS".equalsIgnoreCase(ligne.getCategorie().trim())) {
            return "Débours";
        }
        String typePrestation = ligne.getTypePrestation();
        if (typePrestation == null || typePrestation.isBlank()) {
            return "Prestation";
        }
        if ("ABONNEMENT_MENSUEL".equalsIgnoreCase(typePrestation.trim())) {
            return "Abonnement";
        }
        if ("PRESTATION".equalsIgnoreCase(typePrestation.trim())) {
            return "Prestation";
        }
        return typePrestation;
    }

    /** Libellé de la prestation : service catalogue, ou désignation du débours. */
    private static String libelleLigne(LigneService ligne) {
        if (ligne.getService() != null && ligne.getService().getNomService() != null
                && !ligne.getService().getNomService().isBlank()) {
            return ligne.getService().getNomService();
        }
        if (ligne.getDesignationDebours() != null
                && !ligne.getDesignationDebours().isBlank()) {
            return ligne.getDesignationDebours();
        }
        return "-";
    }

    private static void services(Document doc, DemandeService demande, PdfStyleFacture st) {
        PdfComposants.section(doc, "Services souhaités");
        PdfPTable services = new PdfPTable(2);
        services.setWidthPercentage(100);
        services.setWidths(new float[]{5f, 2.4f});
        services.setHeaderRows(1);
        PdfComposants.faTh(services, st, "SERVICE", Element.ALIGN_LEFT);
        PdfComposants.faTh(services, st, "TYPE DE SERVICE", Element.ALIGN_CENTER);

        List<LigneService> lignes = lignesTriees(demande);
        if (lignes.isEmpty()) {
            PdfPCell aucun = PdfComposants.faCellule(st,
                    new Phrase("Aucun service sélectionné", st.td), Element.ALIGN_LEFT);
            aucun.setColspan(2);
            services.addCell(aucun);
        } else {
            int index = 0;
            for (LigneService ligne : lignes) {
                boolean zebra = index++ % 2 == 1;
                Paragraph service = new Paragraph();
                // Nom du service en évidence ; description nettement plus petite.
                service.add(new Chunk(PdfFormats.valeur(libelleLigne(ligne)),
                        PdfTheme.font(st.tdGras.getSize() * 1.12f, Font.BOLD, PdfTheme.TEXTE)));
                String description = ligne.getService() != null
                        ? ligne.getService().getDescription() : null;
                Paragraph detail = PdfDescription.rendre(description, st, 0.82f);
                if (!detail.isEmpty()) {
                    service.add(new Chunk("\n", st.petit));
                    service.add(detail);
                }
                PdfPCell celluleService = PdfComposants.faCellule(
                        st, service, Element.ALIGN_LEFT);
                celluleService.setBorder(Rectangle.BOTTOM);
                celluleService.setBorderColor(PdfTheme.GRIS_BORDURE);
                celluleService.setBorderWidth(0.5f);
                if (zebra) {
                    celluleService.setBackgroundColor(PdfTheme.ZEBRA);
                }
                services.addCell(celluleService);
                PdfComposants.faCorps(services, st, new Phrase(typeService(ligne), st.td),
                        Element.ALIGN_CENTER, zebra);
            }
        }
        doc.add(services);
    }

    private static void delai(Document doc, PdfStyleFacture st) {
        PdfPCell delai = PdfComposants.faBoite(st);
        Paragraph p = new Paragraph();
        p.add(new Chunk("DÉLAI D'EXÉCUTION SOUHAITÉ PAR LE CLIENT :  ", st.carteTitre));
        p.add(new Chunk("........................................................", st.td));
        delai.addElement(p);
        doc.add(PdfComposants.boiteFiche(delai));
    }

    private static void observation(Document doc, DemandeService demande, PdfStyleFacture st) {
        PdfPCell obs = PdfComposants.faBoite(st);
        obs.setMinimumHeight(74);
        obs.addElement(new Paragraph("OBSERVATION", st.carteTitre));
        String commentaire = demande.getCommentaire();
        if (commentaire != null && !commentaire.isBlank()) {
            Paragraph p = new Paragraph(commentaire, st.td);
            p.setSpacingBefore(3);
            obs.addElement(p);
        }
        doc.add(PdfComposants.boiteFiche(obs));
    }

    private static void signatures(Document doc, PdfStyleFacture st) {
        PdfPTable signatures = PdfComposants.signaturesStyle(st, st.hSignature,
                new String[]{"Le Client"},
                new String[]{"Le Commercial"},
                new String[]{"Le Responsable du dossier"},
                new String[]{"Manager"});
        signatures.setSpacingBefore(12);
        doc.add(signatures);
    }

}
