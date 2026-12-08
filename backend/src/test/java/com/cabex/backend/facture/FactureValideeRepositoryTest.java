package com.cabex.backend.facture;

import com.cabex.backend.client.entity.Societe;
import com.cabex.backend.client.repository.SocieteRepository;
import com.cabex.backend.demande.entity.DemandeService;
import com.cabex.backend.demande.repository.DemandeServiceRepository;
import com.cabex.backend.facture.entity.FactureValidee;
import com.cabex.backend.facture.repository.FactureValideeRepository;
import com.cabex.backend.paiement.entity.ModePaiement;
import com.cabex.backend.paiement.entity.Paiement;
import com.cabex.backend.paiement.repository.ModePaiementRepository;
import com.cabex.backend.paiement.repository.PaiementRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Agrégats du rapport client sur la base des factures validées et de leurs paiements. */
@DataJpaTest
class FactureValideeRepositoryTest {

    @Autowired private FactureValideeRepository factureValideeRepository;
    @Autowired private DemandeServiceRepository demandeRepository;
    @Autowired private SocieteRepository societeRepository;
    @Autowired private ModePaiementRepository modePaiementRepository;
    @Autowired private PaiementRepository paiementRepository;

    @Test
    void montantsParClientRapportSommeFacturesEtPaiementsRattaches() {
        Societe societe = societeRepository.save(Societe.builder()
                .nomSociete("Atlas Conseil").build());
        DemandeService demande = demandeRepository.save(DemandeService.builder()
                .referenceDemande("DEM-2026-30001").societe(societe)
                .dateDemande(LocalDate.of(2026, 10, 10)).actif(true).build());
        FactureValidee facture = factureValideeRepository.save(FactureValidee.builder()
                .referenceFactureValidee("00001EXT/TNR/2026")
                .demande(demande).montant(new BigDecimal("100000")).build());
        ModePaiement mode = modePaiementRepository.save(ModePaiement.builder()
                .code("ESP").libelle("Espèces").actif(true).build());
        paiementRepository.save(Paiement.builder().referencePaiement("PAY-2026-30001")
                .demande(demande).factureValidee(facture).modePaiement(mode)
                .datePaiement(LocalDate.of(2026, 10, 15))
                .montantPaye(new BigDecimal("40000")).actif(true).build());
        paiementRepository.save(Paiement.builder().referencePaiement("PAY-2026-30002")
                .demande(demande).factureValidee(facture).modePaiement(mode)
                .datePaiement(LocalDate.of(2026, 10, 16))
                .montantPaye(new BigDecimal("999999")).actif(false).build());

        List<Object[]> resultat = factureValideeRepository.montantsParClientRapport(
                null, null, null, null, null, null);

        assertEquals(1, resultat.size());
        Object[] ligne = resultat.get(0);
        assertEquals(societe.getId(), ligne[0]);
        assertEquals(0, new BigDecimal("100000").compareTo((BigDecimal) ligne[1]));
        assertEquals(0, new BigDecimal("40000").compareTo((BigDecimal) ligne[2]));
    }
}
