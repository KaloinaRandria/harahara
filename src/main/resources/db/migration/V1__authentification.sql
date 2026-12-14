-- =====================================================================
-- V1 : authentification (utilisateurs, roles, liaison ManyToMany)
-- Execute dans TOUS les environnements (dev, uat, prod).
--
--   - mot de passe temporaire : genere par le systeme a la creation ou a la
--     reinitialisation ; l'utilisateur doit le changer a sa connexion suivante
--   - suivi : date du dernier changement de mot de passe, derniere connexion
--   - roles MAKER / CHECKER : double controle (principe des 4 yeux), le
--     validateur d'une operation n'est jamais celui qui l'a saisie
-- Pas de suppression d'utilisateur : on desactive (tracabilite des operations).
-- =====================================================================

CREATE TABLE role (
    id          BIGSERIAL    PRIMARY KEY,
    code        VARCHAR(50)  NOT NULL UNIQUE,
    libelle     VARCHAR(100) NOT NULL,
    description VARCHAR(255)
);

CREATE TABLE utilisateur (
    id                        BIGSERIAL    PRIMARY KEY,
    username                  VARCHAR(50)  NOT NULL UNIQUE,
    password                  VARCHAR(255) NOT NULL,
    nom_complet               VARCHAR(150) NOT NULL,
    email                     VARCHAR(150) UNIQUE,
    actif                     BOOLEAN      NOT NULL DEFAULT TRUE,
    doit_changer_mot_de_passe BOOLEAN      NOT NULL DEFAULT FALSE,
    date_mot_de_passe         TIMESTAMP,
    derniere_connexion        TIMESTAMP,
    date_creation             TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    date_modification         TIMESTAMP
);

-- Un utilisateur peut avoir plusieurs roles (ManyToMany)
CREATE TABLE utilisateur_role (
    utilisateur_id BIGINT NOT NULL REFERENCES utilisateur (id) ON DELETE CASCADE,
    role_id        BIGINT NOT NULL REFERENCES role (id)        ON DELETE RESTRICT,
    PRIMARY KEY (utilisateur_id, role_id)
);

CREATE INDEX idx_utilisateur_role_role ON utilisateur_role (role_id);

-- Roles de reference (necessaires en production aussi)
INSERT INTO role (code, libelle, description) VALUES
    ('ADMIN',              'Administrateur',
     'Accès complet : paramètres, prix de vente, utilisateurs et tableaux de bord.'),
    ('GESTIONNAIRE_STOCK', 'Gestionnaire de stock',
     'Consulte le stock, ouvre et compte les inventaires.'),
    ('VENDEUR',            'Vendeur',
     'Saisit les ventes, gère les clients, les encaissements et les avoirs.'),
    ('ACHETEUR',           'Acheteur',
     'Gère les commandes d''achat et les fournisseurs locaux.'),
    ('MAKER',              'Initiateur (création des opérations)',
     'Saisit les opérations soumises à validation (réceptions…).'),
    ('CHECKER',            'Validateur (validation des opérations)',
     'Valide ou rejette les opérations saisies par d''autres (réceptions, ventes, inventaires).');
