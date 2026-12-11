-- =============================================================
-- Contacts du personnel du cabinet + permissions associées
-- Date : 11/12/2026
-- Base existante uniquement (BD_corrige.sql contient déjà ces objets).
-- La lecture est ouverte à tous les rôles métier ; la manipulation est
-- réservée à SUPER_ADMIN et ADMIN.
-- Script réexécutable (gardes information_schema / NOT EXISTS).
-- =============================================================

USE gestion_externalisation;

SET @ddl = IF(
    (SELECT COUNT(*) FROM information_schema.TABLES
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'contact_personnel') = 0,
    'CREATE TABLE contact_personnel (
        id INT AUTO_INCREMENT PRIMARY KEY,
        nom VARCHAR(200) NOT NULL,
        telephone VARCHAR(50),
        email VARCHAR(150) NOT NULL,
        actif BOOLEAN NOT NULL DEFAULT TRUE,
        poste VARCHAR(150),
        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
    ) ENGINE=InnoDB',
    'SELECT 1'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'contact_personnel'
       AND INDEX_NAME = 'idx_contact_personnel_actif') = 0,
    'CREATE INDEX idx_contact_personnel_actif ON contact_personnel(actif)',
    'SELECT 1'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

INSERT INTO permission (code_permission, nom_permission, module, description)
SELECT src.c, src.n, src.m, src.d
FROM (
    SELECT 'CONTACT_PERSONNEL_VIEW' c,
           'Consulter les contacts du personnel' n,
           'CONTACT' m,
           'Consulter la liste des contacts du cabinet' d
    UNION ALL
    SELECT 'CONTACT_PERSONNEL_MANAGE',
           'Gérer les contacts du personnel',
           'CONTACT',
           'Créer, modifier et désactiver les contacts du cabinet'
) src
WHERE NOT EXISTS (
    SELECT 1 FROM permission p WHERE p.code_permission = src.c
);

-- Lecture : tous les rôles métier (permet de choisir une copie d'e-mail).
INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM role_utilisateur r
CROSS JOIN permission p
WHERE r.nom_role IN ('SUPER_ADMIN', 'ADMIN', 'ACCUEIL', 'ECONOMAT')
  AND p.code_permission = 'CONTACT_PERSONNEL_VIEW'
  AND NOT EXISTS (
      SELECT 1 FROM role_permission rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

-- Manipulation : administration uniquement.
INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM role_utilisateur r
CROSS JOIN permission p
WHERE r.nom_role IN ('SUPER_ADMIN', 'ADMIN')
  AND p.code_permission = 'CONTACT_PERSONNEL_MANAGE'
  AND NOT EXISTS (
      SELECT 1 FROM role_permission rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );
