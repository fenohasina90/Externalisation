-- =============================================================
-- Copie du personnel sur l'e-mail automatique de paiement
-- Date : 11/12/2026
-- Base existante uniquement (BD_corrige.sql contient déjà la ligne).
-- La valeur est une liste d'identifiants de contact_personnel séparés
-- par des virgules ; vide = aucune copie vers le personnel.
-- Script réexécutable (garde NOT EXISTS).
-- =============================================================

USE gestion_externalisation;

INSERT INTO configuration (cle, valeur, type_valeur, description)
SELECT
    'COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS',
    '',
    'STRING',
    'Contacts du personnel (identifiants séparés par des virgules) mis en copie de l''e-mail automatique envoyé après un paiement'
WHERE NOT EXISTS (
    SELECT 1 FROM configuration
    WHERE cle = 'COPIE_PAIEMENT_AUTOMATIQUE_CONTACTS'
);
