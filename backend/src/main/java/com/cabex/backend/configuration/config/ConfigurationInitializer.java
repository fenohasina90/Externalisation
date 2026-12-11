package com.cabex.backend.configuration.config;

import com.cabex.backend.configuration.entity.Configuration;
import com.cabex.backend.configuration.repository.ConfigurationRepository;
import com.cabex.backend.configuration.service.ConfigurationKeys;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;

/** Garantit la présence des paramètres ajoutés après l'initialisation de la base. */
@org.springframework.context.annotation.Configuration
public class ConfigurationInitializer {

    @Bean
    public CommandLineRunner initHeureSauvegarde(ConfigurationRepository repository) {
        return args -> {
            if (!repository.existsByCle(ConfigurationKeys.HEURE_SAUVEGARDE_AUTOMATIQUE)) {
                repository.save(Configuration.builder()
                        .cle(ConfigurationKeys.HEURE_SAUVEGARDE_AUTOMATIQUE)
                        .valeur("02:00")
                        .typeValeur("TIME")
                        .description("Heure de la sauvegarde automatique quotidienne (heure du serveur, HH:mm)")
                        .modifiable(true)
                        .build());
            }
        };
    }

    @Bean
    public CommandLineRunner initCopiePaiementAutomatique(ConfigurationRepository repository) {
        return args -> {
            if (!repository.existsByCle(ConfigurationKeys.COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS)) {
                repository.save(Configuration.builder()
                        .cle(ConfigurationKeys.COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS)
                        .valeur("")
                        .typeValeur("STRING")
                        .description("Contacts du personnel (identifiants séparés par des virgules) "
                                + "mis en copie de l'e-mail automatique de paiement")
                        .modifiable(true)
                        .build());
            }
        };
    }

    @Bean
    public CommandLineRunner initSignatureEmail(ConfigurationRepository repository) {
        return args -> {
            if (!repository.existsByCle(ConfigurationKeys.SIGNATURE_EMAIL)) {
                repository.save(Configuration.builder()
                        .cle(ConfigurationKeys.SIGNATURE_EMAIL)
                        .valeur("")
                        .typeValeur("STRING")
                        .description("Signature HTML ajoutée automatiquement à tous les e-mails envoyés "
                                + "(vide = aucune signature)")
                        .modifiable(true)
                        .build());
            }
        };
    }
}
