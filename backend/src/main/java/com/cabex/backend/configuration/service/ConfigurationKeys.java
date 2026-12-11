package com.cabex.backend.configuration.service;

/** Clés de configuration applicative utilisées par les traitements métier. */
public final class ConfigurationKeys {

    /**
     * Alerte de retard de paiement (prestation et débours) : nombre de jours
     * après la validation de la facture avant de déclencher la notification.
     */
    public static final String JOURS_RETARD_PRESTATION_DEBOURS = "JOURS_RETARD_PRESTATION_DEBOURS";
    public static final int JOURS_RETARD_PRESTATION_DEBOURS_DEFAUT = 5;

    /**
     * Alerte de retard de paiement (abonnement mensuel) : nombre de jours
     * après la date d'émission de la facture mensuelle avant de déclencher la notification.
     */
    public static final String JOURS_RETARD_ABONNEMENT = "JOURS_RETARD_ABONNEMENT";
    public static final int JOURS_RETARD_ABONNEMENT_DEFAUT = 7;

    /**
     * Jour du mois de création de la facture mensuelle d'abonnement — rappel
     * uniquement ; la facture peut toujours être créée à n'importe quelle date.
     */
    public static final String JOUR_CREATION_FACTURE_MENSUELLE = "JOUR_CREATION_FACTURE_MENSUELLE";
    public static final int JOUR_CREATION_FACTURE_MENSUELLE_DEFAUT = 15;

    /**
     * Nombre de jours avant la date de création mensuelle prévue pour envoyer
     * un rappel de création (le jour J, un rappel est également émis).
     */
    public static final String JOURS_RAPPEL_AVANT_CREATION_MENSUELLE = "JOURS_RAPPEL_AVANT_CREATION_MENSUELLE";
    public static final int JOURS_RAPPEL_AVANT_CREATION_MENSUELLE_DEFAUT = 5;

    public static final String HEURE_SAUVEGARDE_AUTOMATIQUE = "HEURE_SAUVEGARDE_AUTOMATIQUE";

    /**
     * Signature HTML ajoutée automatiquement à tous les e-mails envoyés.
     * Vide (ou absente) = aucun ajout de signature.
     */
    public static final String SIGNATURE_EMAIL = "SIGNATURE_EMAIL";

    /**
     * Contacts du personnel du cabinet à mettre systématiquement en copie de
     * l'e-mail <strong>automatique</strong> envoyé après l'enregistrement d'un paiement.
     * Valeur : identifiants de contact séparés par des virgules ; vide = aucune copie.
     * Les envois manuels restent indépendants : ils choisissent leurs copies au moment de l'envoi.
     */
    public static final String COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS =
            "COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS";

    private ConfigurationKeys() {
    }
}
