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

        Map<Integer, Cumul> cumuls = new HashMap<>();
        for (LigneService ligne : lignes) {
            cumuls.put(ligne.getId(), new Cumul());
        }
        for (FactureValidee fv : factures) {
            Map<Integer, BigDecimal> poids = repartir(fv, lignes, totalTarifs);
            BigDecimal payeBrut = paiementRepository.sommePayeeParFactureValidee(fv.getId());
            final BigDecimal paye = payeBrut != null ? payeBrut : BigDecimal.ZERO;
            BigDecimal montant = fv.getMontant() != null ? fv.getMontant() : BigDecimal.ZERO;
            boolean abonnement = fv.getMois() != null;
            LocalDate emission = fv.getValideLe() != null ? fv.getValideLe().toLocalDate() : null;
            poids.forEach((ligneId, part) -> {
                Cumul c = cumuls.computeIfAbsent(ligneId, k -> new Cumul());
                c.montant = c.montant.add(montant.multiply(part));
                c.paye = c.paye.add(paye.multiply(part));
                if (emission != null && (c.emission == null || emission.isAfter(c.emission))) {
                    c.emission = emission;
                }
                c.abonnement = c.abonnement || abonnement;
            });
        }

        List<ServiceFinancier> services = new ArrayList<>();
        BigDecimal totalFacture = BigDecimal.ZERO;
        BigDecimal totalPaye = BigDecimal.ZERO;
        BigDecimal totalReste = BigDecimal.ZERO;
        for (LigneService ligne : lignes) {
            Cumul c = cumuls.getOrDefault(ligne.getId(), new Cumul());
            BigDecimal reste = c.montant.subtract(c.paye).max(BigDecimal.ZERO);
            String situation = classer(c, reste, aujourd, seuilPrestation, seuilAbonnement);
            services.add(new ServiceFinancier(
                    ligne.getId(),
                    libelle(ligne),
                    ligne.getStatut(),
                    c.montant, c.paye, reste, situation));
            totalFacture = totalFacture.add(c.montant);
            totalPaye = totalPaye.add(c.paye);
            totalReste = totalReste.add(reste);
        }

        String situationGenerale = situationGenerale(services, lignes);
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
    private String situationGenerale(List<ServiceFinancier> services, List<LigneService> lignes) {
        List<ServiceFinancier> actifs = new ArrayList<>();
        for (int i = 0; i < services.size(); i++) {
            String statut = lignes.get(i).getStatut();
            if (statut != null && (statut.equalsIgnoreCase("EN_COURS")
                    || statut.equalsIgnoreCase("PARTIEL")
                    || statut.equalsIgnoreCase("NON_PAYEE"))) {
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

    /** Poids de chaque ligne dans une facture validée (prorata en mode unique). */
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

    private static class Cumul {
        private BigDecimal montant = BigDecimal.ZERO;
        private BigDecimal paye = BigDecimal.ZERO;
        private LocalDate emission;
        private boolean abonnement;
    }
}
