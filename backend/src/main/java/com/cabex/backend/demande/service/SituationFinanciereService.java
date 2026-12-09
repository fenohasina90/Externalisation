package com.cabex.backend.demande.service;

import com.cabex.backend.configuration.service.ConfigurationKeys;
import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.demande.dto.SituationFinanciereResponse;
import com.cabex.backend.demande.dto.SituationFinanciereResponse.ServiceFinancier;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.entity.LigneService;
import com.cabex.backend.demande.mapper.DemandeMapper;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.demande.repository.LigneServiceRepository;
import com.cabex.backend.exception.ErrorMessages;
import com.cabex.backend.exception.ResourceNotFoundException;
import com.cabex.backend.facture.entity.FactureValidee;
import com.cabex.backend.facture.entity.FactureValideeLigne;
import com.cabex.backend.facture.repository.FactureValideeRepository;
import com.cabex.backend.paiement.repository.PaiementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Calcule la situation financière d'une demande service par service, en se
 * basant sur le montant des factures validées liées à chaque ligne.
 * En mode « unique », la facture globale est répartie au prorata des tarifs.
 */
@Service
public class SituationFinanciereService {

    private final DemandeServiceRepository demandeRepository;
    private final LigneServiceRepository ligneRepository;
    private final FactureValideeRepository factureValideeRepository;
    private final PaiementRepository paiementRepository;
    private final ConfigurationService configurationService;

    public SituationFinanciereService(DemandeServiceRepository demandeRepository,
                                       LigneServiceRepository ligneRepository,
                                       FactureValideeRepository factureValideeRepository,
                                       PaiementRepository paiementRepository,
                                       ConfigurationService configurationService) {
        this.demandeRepository = demandeRepository;
        this.ligneRepository = ligneRepository;
        this.factureValideeRepository = factureValideeRepository;
        this.paiementRepository = paiementRepository;
        this.configurationService = configurationService;
    }

    @Transactional(readOnly = true)
    public SituationFinanciereResponse calculer(Integer demandeId) {
        DemandeService demande = demandeRepository.findById(demandeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorMessages.introuvable("Demande", demandeId)));
        List<LigneService> lignes = ligneRepository.findByDemandeId(demandeId);
        List<FactureValidee> factures = factureValideeRepository.findByDemandeIdOrderByIdAsc(demandeId);

        BigDecimal totalTarifs = lignes.stream()
                .map(this::montantAttenduLigne)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int seuilPrestation = Math.max(0, configurationService.lireEntier(
                ConfigurationKeys.JOURS_RETARD_PRESTATION_DEBOURS,
                ConfigurationKeys.JOURS_RETARD_PRESTATION_DEBOURS_DEFAUT));
        int seuilAbonnement = Math.max(0, configurationService.lireEntier(
                ConfigurationKeys.JOURS_RETARD_ABONNEMENT,
                ConfigurationKeys.JOURS_RETARD_ABONNEMENT_DEFAUT));
        LocalDate aujourd = LocalDate.now();

        // En mode UNIQUE, tous les services d'une même facture forment un seul
        // groupe : le montant reste entier et les libellés sont concaténés.
        Map<Integer, String> groupeParLigne = new HashMap<>();
        for (LigneService ligne : lignes) {
            groupeParLigne.put(ligne.getId(), "l:" + ligne.getId());
        }
        for (FactureValidee fv : factures) {
            if (estUnique(fv) && fv.getFactureProforma().getLignes() != null) {
                String cle = "u:" + fv.getFactureProforma().getId();
                for (LigneService ligne : fv.getFactureProforma().getLignes()) {
                    groupeParLigne.put(ligne.getId(), cle);
                }
            }
        }

        Map<String, Groupe> groupes = new LinkedHashMap<>();
        for (LigneService ligne : lignes) {
            String cle = groupeParLigne.get(ligne.getId());
            Groupe g = groupes.computeIfAbsent(cle, k -> {
                Groupe nouveau = new Groupe();
                nouveau.ligneServiceId = "u:".equals(cle.substring(0, 2)) ? null : ligne.getId();
                nouveau.statut = "u:".equals(cle.substring(0, 2)) ? "UNIQUE" : ligne.getStatut();
                nouveau.actif = estEnCours(ligne.getStatut());
                return nouveau;
            });
            if (g.libelle == null) {
                g.libelle = libelle(ligne);
            } else {
                g.libelle = g.libelle + " · " + libelle(ligne);
            }
            g.actif = g.actif || estEnCours(ligne.getStatut());
        }

        for (FactureValidee fv : factures) {
            Map<Integer, BigDecimal> poids;
            if (estUnique(fv)) {
                poids = new HashMap<>();
                if (fv.getFactureProforma().getLignes() != null) {
                    LigneService premiere = fv.getFactureProforma().getLignes().stream()
                            .findFirst().orElse(null);
                    if (premiere != null) {
                        poids.put(premiere.getId(), BigDecimal.ONE);
                    }
                }
            } else {
                poids = repartir(fv, lignes, totalTarifs);
            }
            BigDecimal payeBrut = paiementRepository.sommePayeeParFactureValidee(fv.getId());
            final BigDecimal paye = payeBrut != null ? payeBrut : BigDecimal.ZERO;
            BigDecimal montant = fv.getMontant() != null ? fv.getMontant() : BigDecimal.ZERO;
            boolean abonnement = fv.getMois() != null;
            LocalDate emission = fv.getValideLe() != null ? fv.getValideLe().toLocalDate() : null;
            poids.forEach((ligneId, part) -> {
                String cle = groupeParLigne.getOrDefault(ligneId, "l:" + ligneId);
                Groupe c = groupes.computeIfAbsent(cle, k -> new Groupe());
                c.montant = c.montant.add(montant.multiply(part));
                c.paye = c.paye.add(paye.multiply(part));
                if (emission != null && (c.emission == null || emission.isAfter(c.emission))) {
                    c.emission = emission;
                }
                c.abonnement = c.abonnement || abonnement;
            });
        }

        List<ServiceFinancier> services = new ArrayList<>();
        List<Boolean> actifs = new ArrayList<>();
        BigDecimal totalFacture = BigDecimal.ZERO;
        BigDecimal totalPaye = BigDecimal.ZERO;
        BigDecimal totalReste = BigDecimal.ZERO;
        for (Groupe g : groupes.values()) {
            BigDecimal reste = g.montant.subtract(g.paye).max(BigDecimal.ZERO);
            String situation = classer(g, reste, aujourd, seuilPrestation, seuilAbonnement);
            services.add(new ServiceFinancier(
                    g.ligneServiceId, g.libelle, g.statut, g.montant, g.paye, reste, situation));
            actifs.add(g.actif);
            totalFacture = totalFacture.add(g.montant);
            totalPaye = totalPaye.add(g.paye);
            totalReste = totalReste.add(reste);
        }

        String situationGenerale = situationGenerale(services, actifs);
        return new SituationFinanciereResponse(
                totalFacture, totalPaye, totalReste, situationGenerale, services);
    }

    /** Situation du service : retard prioritaire, puis soldé, partiel, en attente. */
    private String classer(Cumul c, BigDecimal reste, LocalDate aujourd,
                           int seuilPrestation, int seuilAbonnement) {
        if (c.montant.signum() == 0) {
            return "NON_PLANIFIE";
        }
        if (reste.signum() <= 0) {
            return "PAYE";
        }
        int seuil = c.abonnement ? seuilAbonnement : seuilPrestation;
        if (c.emission != null && aujourd.isAfter(c.emission.plusDays(seuil))) {
            return "EN_RETARD";
        }
        return c.paye.signum() > 0 ? "PARTIEL" : "EN_ATTENTE";
    }

    /**
     * La situation de la demande est celle des services encore en cours.
     * S'il y en a plusieurs, « EN_RETARD » est prioritaire.
     */
    private String situationGenerale(List<ServiceFinancier> services, List<Boolean> estActif) {
        List<ServiceFinancier> actifs = new ArrayList<>();
        for (int i = 0; i < services.size(); i++) {
            if (Boolean.TRUE.equals(estActif.get(i))) {
                actifs.add(services.get(i));
            }
        }
        List<ServiceFinancier> cibles = actifs.isEmpty() ? services : actifs;
        if (cibles.isEmpty()) {
            return "NON_PLANIFIE";
        }
        if (cibles.stream().anyMatch(s -> "EN_RETARD".equals(s.situation()))) {
            return "EN_RETARD";
        }
        if (cibles.stream().anyMatch(s -> "PARTIEL".equals(s.situation()))) {
            return "PARTIEL";
        }
        if (cibles.stream().anyMatch(s -> "EN_ATTENTE".equals(s.situation()))) {
            return "EN_ATTENTE";
        }
        if (cibles.stream().allMatch(s -> "PAYE".equals(s.situation()))) {
            return "PAYE";
        }
        return "NON_PLANIFIE";
    }

    private boolean estUnique(FactureValidee fv) {
        return fv.getFactureProforma() != null
                && "UNIQUE".equalsIgnoreCase(fv.getFactureProforma().getModeFacturation());
    }

    private boolean estEnCours(String statut) {
        return statut != null && (statut.equalsIgnoreCase("EN_COURS")
                || statut.equalsIgnoreCase("PARTIEL")
                || statut.equalsIgnoreCase("NON_PAYEE"));
    }

    /** Poids de chaque ligne dans une facture validée (hors mode unique). */
    private Map<Integer, BigDecimal> repartir(FactureValidee fv, List<LigneService> lignes,
                                              BigDecimal totalTarifs) {
        Map<Integer, BigDecimal> poids = new HashMap<>();
        if (fv.getLignes() != null && !fv.getLignes().isEmpty()) {
            BigDecimal total = fv.getLignes().stream()
                    .map(FactureValideeLigne::getMontant)
                    .filter(m -> m != null)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (total.signum() > 0) {
                for (FactureValideeLigne l : fv.getLignes()) {
                    if (l.getLigneService() != null && l.getMontant() != null) {
                        poids.merge(l.getLigneService().getId(),
                                l.getMontant().divide(total, 8, RoundingMode.HALF_UP),
                                BigDecimal::add);
                    }
                }
            }
            return poids;
        }
        if (fv.getLigneService() != null) {
            poids.put(fv.getLigneService().getId(), BigDecimal.ONE);
            return poids;
        }
        if (fv.getFactureProforma() != null && fv.getFactureProforma().getLignes() != null) {
            boolean unique = "UNIQUE".equalsIgnoreCase(fv.getFactureProforma().getModeFacturation());
            for (LigneService ligne : fv.getFactureProforma().getLignes()) {
                if (unique && totalTarifs.signum() > 0) {
                    poids.merge(ligne.getId(),
                            montantAttenduLigne(ligne).divide(totalTarifs, 8, RoundingMode.HALF_UP),
                            BigDecimal::add);
                } else {
                    poids.merge(ligne.getId(), BigDecimal.ONE, BigDecimal::add);
                }
            }
        }
        return poids;
    }

    private BigDecimal montantAttenduLigne(LigneService ligne) {
        if (LigneServiceService.estDebours(ligne)) {
            return ligne.getMontantDebours() != null ? ligne.getMontantDebours() : BigDecimal.ZERO;
        }
        return ligne.getTarif() != null ? ligne.getTarif() : BigDecimal.ZERO;
    }

    private String libelle(LigneService ligne) {
        if (LigneServiceService.estDebours(ligne) && ligne.getDesignationDebours() != null) {
            return ligne.getDesignationDebours();
        }
        return DemandeMapper.libelleLigne(ligne);
    }

    private static class Groupe extends Cumul {
        private Integer ligneServiceId;
        private String libelle;
        private String statut;
        private boolean actif;
    }

    private static class Cumul {
        BigDecimal montant = BigDecimal.ZERO;
        BigDecimal paye = BigDecimal.ZERO;
        LocalDate emission;
        boolean abonnement;
    }
}
