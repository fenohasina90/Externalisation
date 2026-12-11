-- =============================================================
-- Signature automatique des e-mails
-- Date : 11/12/2026
-- Base existante uniquement (BD_corrige.sql contient déjà la ligne).
-- La valeur est un HTML libre ; vide = aucune signature ajoutée.
-- Script réexécutable (garde NOT EXISTS).
-- =============================================================

USE gestion_externalisation;

INSERT INTO configuration (cle, valeur, type_valeur, description)
SELECT
    'SIGNATURE_EMAIL',
    '',
    'STRING',
    'Signature HTML ajoutée automatiquement à tous les e-mails envoyés (vide = aucune signature)'
WHERE NOT EXISTS (
    SELECT 1 FROM configuration
    WHERE cle = 'SIGNATURE_EMAIL'
);
