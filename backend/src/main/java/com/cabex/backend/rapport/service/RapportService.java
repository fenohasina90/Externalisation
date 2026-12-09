package com.cabex.backend.rapport.service;

import com.cabex.backend.client.repository.SocieteRepository;
import com.cabex.backend.demande.dto.DemandeResponse;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.entity.LigneService;
import com.cabex.backend.demande.mapper.DemandeMapper;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.demande.repository.HistoriqueDemandeRepository;
import com.cabex.backend.demande.service.LigneServiceService;
import com.cabex.backend.configuration.service.ConfigurationKeys;
import com.cabex.backend.configuration.service.ConfigurationService;
import com.cabex.backend.facture.repository.FactureValideeRepository;
import com.cabex.backend.paiement.entity.Paiement;
import com.cabex.backend.paiement.repository.PaiementRepository;
import com.cabex.backend.rapport.dto.RapportClientLigne;
import com.cabex.backend.rapport.dto.RapportFilter;
import com.cabex.backend.rapport.dto.RapportFinancierMode;
import com.cabex.backend.rapport.dto.RapportFinancierResponse;
import com.cabex.backend.rapport.dto.RapportGeneralResponse;
import com.cabex.backend.rapport.dto.RapportPaiementLigne;
import com.cabex.backend.rapport.dto.RapportServiceLigne;
import com.cabex.backend.service.repository.ServiceRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Service
public class RapportService {

    private final DemandeServiceRepository demandeRepository;
    private final HistoriqueDemandeRepository historiqueRepository;
    private final PaiementRepository paiementRepository;
    private final SocieteRepository societeRepository;
    private final ServiceRepository serviceRepository;
    private final LigneServiceService ligneService;
    private final FactureValideeRepository factureValideeRepository;
    private final ConfigurationService configurationService;

    public RapportService(DemandeServiceRepository demandeRepository,
                          HistoriqueDemandeRepository historiqueRepository,
                          PaiementRepository paiementRepository,
                          SocieteRepository societeRepository,
                          ServiceRepository serviceRepository,
                          LigneServiceService ligneService,
                          FactureValideeRepository factureValideeRepository,
                          ConfigurationService configurationService) {
        this.demandeRepository = demandeRepository;
        this.historiqueRepository = historiqueRepository;
        this.paiementRepository = paiementRepository;
        this.societeRepository = societeRepository;
        this.serviceRepository = serviceRepository;
        this.ligneService = ligneService;
        this.factureValideeRepository = factureValideeRepository;
        this.configurationService = configurationService;
    }

    @Transactional(readOnly = true)
    public RapportGeneralResponse general(RapportFilter f) {
        List<DemandeService> demandes = demandesFiltrees(f);
        BigDecimal encaisse = fin(f);
        BigDecimal total = sommeFacturesPayables(f);
        return new RapportGeneralResponse(
                societeRepository.countByActifTrue(),
                demandes.size(),
                serviceRepository.countByActifTrue(),
                total,
                encaisse,
                total.subtract(encaisse).max(BigDecimal.ZERO),
                paiementEnRetardMontant(f),
                paiementEnRetardNombre(f)
        );
    }

    @Transactional(readOnly = true)
    public RapportFinancierResponse financier(RapportFilter f) {
        List<DemandeService> demandes = demandesFiltrees(f);
        BigDecimal total = sommeFacturesPayables(f);
        BigDecimal encaisse = fin(f);
        BigDecimal reste = total.subtract(encaisse).max(BigDecimal.ZERO);
        BigDecimal enRetard = paiementEnRetardMontant(f);
        List<RapportFinancierMode> parMode = paiementRepository
                .sommeParMode(f.dateDebut(), f.dateFin(), f.clientId(), f.serviceId())
                .stream()
                .map(o -> new RapportFinancierMode((String) o[0], toBigDecimal(o[1])))
                .sorted(Comparator.comparing(RapportFinancierMode::mode))
                .toList();
        return new RapportFinancierResponse(total, encaisse, reste, enRetard, parMode);
    }

    @Transactional(readOnly = true)
    public List<RapportClientLigne> clients(RapportFilter f) {
        Map<Integer, List<DemandeService>> parClient = new LinkedHashMap<>();
        for (DemandeService d : demandesFiltrees(f)) {
            // Demandes de création d'entreprise : pas encore de société liée.
            Integer cle = d.getSociete() != null ? d.getSociete().getId() : null;
            parClient.computeIfAbsent(cle, k -> new ArrayList<>()).add(d);
        }
        // Base unique, identique à la fiche « Facturation » du client : montants des
        // factures validées et paiements rattachés à ces mêmes factures.
        Map<Integer, BigDecimal[]> montantsParClient = new LinkedHashMap<>();
        for (Object[] o : factureValideeRepository.montantsParClientRapport(
                f.dateDebut(), f.dateFin(), f.clientId(), f.serviceId(),
                f.commercialId(), f.statut())) {
            Integer cle = o[0] != null ? (Integer) o[0] : null;
            montantsParClient.put(cle, new BigDecimal[]{
                    toBigDecimal(o[1]), toBigDecimal(o[2])});
        }
        return parClient.entrySet().stream().map(e -> {
            Integer clientId = e.getKey();
            List<DemandeService> list = e.getValue();
            BigDecimal[] montants = montantsParClient.getOrDefault(clientId,
                    new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            BigDecimal total = montants[0];
            BigDecimal paye = montants[1];
            String nom = clientId == null
                    ? "Création d'entreprise (sans société)"
                    : list.get(0).getSociete().getNomSociete();
            return new RapportClientLigne(clientId,
                    nom,
                    list.size(), total, paye, total.subtract(paye).max(BigDecimal.ZERO));
        }).sorted(Comparator.comparingLong(RapportClientLigne::nombreDemandes).reversed()).toList();
    }

    @Transactional(readOnly = true)
    public List<RapportServiceLigne> services(RapportFilter f) {
        Map<Integer, List<LigneService>> parService = new LinkedHashMap<>();
        for (DemandeService d : demandesFiltrees(f)) {
            if (d.getLignes() == null) {
                continue;
            }
            for (LigneService l : d.getLignes()) {
                if (l.getService() == null) {
                    continue;
                }
                parService.computeIfAbsent(l.getService().getId(), k -> new ArrayList<>()).add(l);
            }
        }
        // Base identique au tableau de bord : factures validées (lignes figées ou
        // repli proforma) + ligne « Débours » avec son montant validé.
        Map<Integer, BigDecimal[]> agregats = new LinkedHashMap<>();
        Map<Integer, String> noms = new LinkedHashMap<>();
        for (Object[] o : factureValideeRepository.sommeServiceFacturesValidees(
                f.dateDebut(), f.dateFin(), f.clientId(), f.serviceId())) {
            Integer serviceId = ((Number) o[0]).intValue();
            noms.put(serviceId, (String) o[1]);
            agregats.put(serviceId, new BigDecimal[]{
                    toBigDecimal(o[3]), BigDecimal.valueOf(((Number) o[2]).longValue())});
        }
        parService.forEach((serviceId, lignes) ->
                noms.putIfAbsent(serviceId, lignes.get(0).getService().getNomService()));

        java.util.Set<Integer> identifiants = new LinkedHashSet<>(parService.keySet());
        identifiants.addAll(agregats.keySet());
        return identifiants.stream().map(serviceId -> {
            List<LigneService> lignes = parService.get(serviceId);
            BigDecimal[] aggregate = agregats.get(serviceId);
            BigDecimal revenu = aggregate != null ? aggregate[0] : BigDecimal.ZERO;
            long nombreDemandes = lignes != null
                    ? lignes.stream().map(l -> l.getDemande().getId()).distinct().count()
                    : aggregate != null ? aggregate[1].longValue() : 0L;
            return new RapportServiceLigne(serviceId,
                    noms.getOrDefault(serviceId, serviceId == 0 ? "Débours" : "Service " + serviceId),
                    null,
                    (int) nombreDemandes,
                    revenu);
        }).sorted(Comparator.comparing(RapportServiceLigne::revenu).reversed()).toList();
    }

    @Transactional(readOnly = true)
    public List<DemandeResponse> demandes(RapportFilter f) {
        return demandesFiltrees(f).stream().map(this::toDemandeResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<RapportPaiementLigne> paiements(RapportFilter f) {
        return paiementRepository.rechercherRapport(f.dateDebut(), f.dateFin(), f.clientId(),
                        f.serviceId(), f.commercialId())
                .stream()
                .map(this::toPaiementLigne)
                .toList();
    }

    public RapportData table(String type, RapportFilter f) {
        return switch (type) {
            case "general" -> tableGeneral(f);
            case "financier" -> tableFinancier(f);
            case "clients" -> tableClients(f);
            case "services" -> tableServices(f);
            case "demandes" -> tableDemandes(f);
            case "paiements" -> tablePaiements(f);
            default -> throw new IllegalArgumentException("Type de rapport inconnu: " + type);
        };
    }

    private RapportData tableGeneral(RapportFilter f) {
        RapportGeneralResponse r = general(f);
        return new RapportData("Rapport général", List.of("Indicateur", "Valeur"),
                List.of(
                        List.of("Nombre de clients", r.nombreClients()),
                        List.of("Nombre de demandes actives", r.nombreDemandes()),
                        List.of("Nombre de services actifs", r.nombreServices()),
                        List.of("Montant total prévu", format(r.montantTotalPrevu())),
                        List.of("Montant encaissé", format(r.montantEncaisse())),
                        List.of("Reste à payer", format(r.resteAPayer())),
                        List.of("Montant en retard", format(r.montantEnRetard())),
                        List.of("Paiements en retard", r.paiementsEnRetard())
                ));
    }

    private RapportData tableFinancier(RapportFilter f) {
        RapportFinancierResponse r = financier(f);
        List<List<Object>> lignes = new ArrayList<>();
        lignes.add(List.of("Montant total prévu", r.montantTotalPrevu()));
        lignes.add(List.of("Montant encaissé", r.montantEncaisse()));
        lignes.add(List.of("Reste à payer", r.resteAPayer()));
        lignes.add(List.of("Montant en retard", r.montantEnRetard()));
        for (RapportFinancierMode m : r.paiementsParMode()) {
            lignes.add(List.of("Encaissé - " + m.mode(), m.montant()));
        }
        return new RapportData("Rapport financier", List.of("Indicateur", "Montant"), lignes);
    }

    private RapportData tableClients(RapportFilter f) {
        List<List<Object>> lignes = new ArrayList<>();
        for (RapportClientLigne c : clients(f)) {
            List<Object> row = new ArrayList<>();
            row.add(c.clientId());
            row.add(c.nomSociete());
            row.add(c.nombreDemandes());
            row.add(format(c.montantTotal()));
            row.add(format(c.montantPaye()));
            row.add(format(c.reste()));
            lignes.add(row);
        }
        return new RapportData("Rapport par client", List.of("ID", "Client", "Nb demandes", "Total", "Encaissé", "Reste"), lignes);
    }

    private RapportData tableServices(RapportFilter f) {
        List<List<Object>> lignes = new ArrayList<>();
        for (RapportServiceLigne s : services(f)) {
            List<Object> row = new ArrayList<>();
            row.add(s.serviceId());
            row.add(s.nomService());
            row.add(s.nomDomaine());
            row.add(s.nombreDemandes());
            row.add(format(s.revenu()));
            lignes.add(row);
        }
        return new RapportData("Rapport par service", List.of("ID", "Service", "Domaine", "Nb demandes", "Revenu"), lignes);
    }

    private RapportData tableDemandes(RapportFilter f) {
        List<List<Object>> lignes = new ArrayList<>();
        for (DemandeResponse d : demandes(f)) {
            List<Object> row = new ArrayList<>();
            row.add(d.referenceDemande());
            row.add(d.nomSociete());
            row.add(d.nomService());
            row.add(d.statutActuel());
            row.add(d.dateDemande());
            row.add(format(d.tarif()));
            row.add(format(d.montantPaye()));
            row.add(format(d.resteAPayer()));
            lignes.add(row);
        }
        return new RapportData("Rapport des demandes",
                List.of("Référence", "Client", "Service", "Statut", "Date", "Tarif", "Payé", "Reste"), lignes);
    }

    private RapportData tablePaiements(RapportFilter f) {
        List<List<Object>> lignes = new ArrayList<>();
        for (RapportPaiementLigne p : paiements(f)) {
            List<Object> row = new ArrayList<>();
            row.add(p.referencePaiement());
            row.add(p.referenceDemande());
            row.add(p.nomSociete());
            row.add(p.modePaiement());
            row.add(p.datePaiement());
            row.add(format(p.montant()));
            lignes.add(row);
        }
        return new RapportData("Rapport des paiements",
                List.of("Référence", "Demande", "Client", "Mode", "Date", "Montant"), lignes);
    }

    /**
     * Total des factures validées <b>payables</b> : ce sont les factures utilisables
     * comme cible d'un paiement (enfants du mode UNIQUE, facture PAR_SERVICE,
     * mensualité d'abonnement). Les demandes encore en attente, la facture générale
     * UNIQUE (non payable) et les débours (gN'hors CA — seules prestation et abonnement comptent)
     * sont exclues.
     */
    private BigDecimal sommeFacturesPayables(RapportFilter f) {
        BigDecimal montant = factureValideeRepository.sommeMontantFacturesPayables(
                f.dateDebut(), f.dateFin(), f.clientId(), f.serviceId());
        return montant == null ? BigDecimal.ZERO : montant;
    }

    private List<DemandeService> demandesFiltrees(RapportFilter f) {
        LocalDate aujourdhui = LocalDate.now();
        java.time.LocalDateTime deadlinePrestationDebours =
                aujourdhui.minusDays(5).atTime(java.time.LocalTime.MAX);
        java.time.LocalDateTime deadlineAbonnement =
                aujourdhui.minusDays(7).atTime(java.time.LocalTime.MAX);
        return demandeRepository.rechercher(null, f.clientId(), f.serviceId(), f.commercialId(),
                        f.statut(), f.dateDebut(), f.dateFin(), null, null, null, null,
                aujourdhui, deadlinePrestationDebours, deadlineAbonnement,
                Pageable.unpaged())
                .getContent();
    }

    private long paiementEnRetardNombre(RapportFilter f) {
        Object[] agg = paiementsEnRetardAgrege(f);
        Number nb = (Number) agg[0];
        return nb != null ? nb.longValue() : 0L;
    }

    private BigDecimal paiementEnRetardMontant(RapportFilter f) {
        Object[] agg = paiementsEnRetardAgrege(f);
        Object raw = agg[1];
        if (raw instanceof BigDecimal big) {
            return big;
        }
        if (raw instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        return BigDecimal.ZERO;
    }

        /**
     * Agrégat paiements en retard : factures validées non soldées au-delà des
     * délais d'alerte configurés (prestation/débours ou mensuelle).
     * Colonnes : index 0 = nombre de factures, index 1 = montant total restant.
     */
    private Object[] paiementsEnRetardAgrege(RapportFilter f) {
        int pdJours = Math.max(0, configurationService.lireEntier(
                ConfigurationKeys.JOURS_RETARD_PRESTATION_DEBOURS,
                ConfigurationKeys.JOURS_RETARD_PRESTATION_DEBOURS_DEFAUT));
        int aboJours = Math.max(0, configurationService.lireEntier(
                ConfigurationKeys.JOURS_RETARD_ABONNEMENT,
                ConfigurationKeys.JOURS_RETARD_ABONNEMENT_DEFAUT));
        LocalDate aujourd = LocalDate.now();
        java.util.List<Object[]> rows = factureValideeRepository.paiementRetardAggregat(
                aujourd.minusDays(pdJours), aujourd.minusDays(aboJours),
                f.clientId(), f.serviceId());
        if (rows.size() == 1) {
            return rows.get(0);
        }
        return new Object[] { 0L, BigDecimal.ZERO };
    }

        private BigDecimal fin(RapportFilter f) {
        return paiementRepository.sommePayeeFacturesPayables(f.dateDebut(), f.dateFin(), f.clientId(), f.serviceId());
    }

    private DemandeResponse toDemandeResponse(DemandeService d) {
        String statut = historiqueRepository.findFirstByDemandeIdOrderByIdDesc(d.getId())
                .map(h -> h.getStatut().getStatut()).orElse(null);
        BigDecimal paye = paiementRepository.sommePayeeParDemande(d.getId());
        if (paye == null) paye = BigDecimal.ZERO;
        BigDecimal total = factureValideeRepository.sommeFacturesPaieablesPourDemande(d.getId());
        if (total == null) total = BigDecimal.ZERO;
        BigDecimal reste = total.subtract(paye).max(BigDecimal.ZERO);
        return DemandeMapper.toResponse(d, statut, paye, reste,
                ligneService.listerParDemande(d.getId()), total);
    }

    private RapportPaiementLigne toPaiementLigne(Paiement p) {
        return new RapportPaiementLigne(p.getId(), p.getReferencePaiement(),
                p.getDemande() != null ? p.getDemande().getReferenceDemande() : null,
                p.getDemande() != null && p.getDemande().getSociete() != null
                        ? p.getDemande().getSociete().getNomSociete() : null,
                p.getModePaiement() != null ? p.getModePaiement().getLibelle() : null,
                p.getDatePaiement(), p.getMontantPaye());
    }

    private String format(BigDecimal b) {
        return b == null ? "0" : b.stripTrailingZeros().toPlainString();
    }

    private BigDecimal toBigDecimal(Object o) {
        return o == null ? BigDecimal.ZERO : new BigDecimal(o.toString());
    }
}
