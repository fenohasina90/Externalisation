-- =========================================================
-- Migration : identifiants légaux de la société cliente
-- Date : 02/12/2026
-- Ajoute NIF, STAT et RCS à la table societe (champs optionnels).
-- À exécuter sur une base existante AVANT de redémarrer le backend,
-- car spring.jpa.hibernate.ddl-auto=validate vérifie le schéma.
-- Pour une installation neuve, BD_corrige.sql contient déjà ces colonnes.
-- =========================================================

USE gestion_externalisation;

ALTER TABLE societe
    ADD COLUMN nif VARCHAR(50) NULL AFTER adresse,
    ADD COLUMN stat VARCHAR(50) NULL AFTER nif,
    ADD COLUMN rcs VARCHAR(50) NULL AFTER stat;
