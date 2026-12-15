-- =====================================================================
-- V12 : fabrication
--   statut_fabrication      : valeur SYSTEME, cycle d'un ordre de fabrication
--   ouvrier                 : personnes a qui les matieres sont remises (pas de compte utilisateur)
--   nomenclature            : recette d'un produit fini (une seule par produit)
--   ligne_nomenclature      : matiere necessaire pour UNE unite de produit fini
--   ordre_fabrication       : OF-2026-0001, une remise de matieres puis une cloture
--   ligne_ordre_fabrication : matiere remise / rendue, recette et CMUP figes
--
-- Le stock bouge deux fois, chaque fois apres controle par une autre personne :
--   1. remise validee  : sortie des matieres au CMUP, fige sur la ligne ;
--   2. cloture validee : retour des matieres non utilisees (au CMUP fige) et entree des
--      produits finis au cout de revient = (matieres consommees + main d'oeuvre) / quantite bonne.
-- Toutes les quantites sont en unites de stock, tous les montants en Ariary.
-- =====================================================================

CREATE TABLE statut_fabrication (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO statut_fabrication (id, code, libelle, couleur) VALUES
    (1, 'BROUILLON',         'Brouillon',         'secondary'),
    (2, 'REMISE_A_VALIDER',  'Remise à valider',  'warning'),
    (3, 'EN_COURS',          'En cours',          'primary'),
    (4, 'CLOTURE_A_VALIDER', 'Clôture à valider', 'warning'),
    (5, 'TERMINE',           'Terminé',           'success'),
    (6, 'ANNULE',            'Annulé',            'dark');

CREATE TABLE ouvrier (
    id            BIGSERIAL    PRIMARY KEY,
    nom           VARCHAR(150) NOT NULL,
    telephone     VARCHAR(50),
    actif         BOOLEAN      NOT NULL DEFAULT TRUE,
    date_creation TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX ux_ouvrier_nom ON ouvrier (LOWER(nom));

CREATE TABLE nomenclature (
    id                BIGSERIAL PRIMARY KEY,
    -- produit fini fabrique : une seule recette par produit
    article_id        BIGINT    NOT NULL UNIQUE REFERENCES article (id),
    observations      TEXT,
    modifie_par_id    BIGINT    NOT NULL REFERENCES utilisateur (id),
    date_modification TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version           BIGINT    NOT NULL DEFAULT 0
);

CREATE TABLE ligne_nomenclature (
    id              BIGSERIAL      PRIMARY KEY,
    nomenclature_id BIGINT         NOT NULL REFERENCES nomenclature (id) ON DELETE CASCADE,
    article_id      BIGINT         NOT NULL REFERENCES article (id),
    -- quantite de matiere pour UNE unite de produit fini
    quantite        NUMERIC(15, 3) NOT NULL CHECK (quantite > 0),
    CONSTRAINT uk_ligne_nomenclature UNIQUE (nomenclature_id, article_id)
);
CREATE INDEX idx_ligne_nomenclature_article ON ligne_nomenclature (article_id);

CREATE TABLE ordre_fabrication (
    id                     BIGSERIAL      PRIMARY KEY,
    numero                 VARCHAR(20)    NOT NULL UNIQUE,
    article_id             BIGINT         NOT NULL REFERENCES article (id),
    ouvrier_id             BIGINT         NOT NULL REFERENCES ouvrier (id),
    date_ordre             DATE           NOT NULL,
    quantite_prevue        NUMERIC(15, 3) NOT NULL CHECK (quantite_prevue > 0),
    statut_id              SMALLINT       NOT NULL REFERENCES statut_fabrication (id),
    observations           TEXT,
    -- remise des matieres
    cree_par_id            BIGINT         NOT NULL REFERENCES utilisateur (id),
    date_creation          TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    remise_validee_par_id  BIGINT         REFERENCES utilisateur (id),
    date_remise            TIMESTAMP,
    -- retour de l'ouvrier et cloture
    quantite_bonne         NUMERIC(15, 3) CHECK (quantite_bonne >= 0),
    quantite_ratee         NUMERIC(15, 3) CHECK (quantite_ratee >= 0),
    main_oeuvre            NUMERIC(18, 2) CHECK (main_oeuvre >= 0),
    observations_cloture   TEXT,
    cloture_saisie_par_id  BIGINT         REFERENCES utilisateur (id),
    date_saisie_cloture    TIMESTAMP,
    cloture_validee_par_id BIGINT         REFERENCES utilisateur (id),
    date_cloture           TIMESTAMP,
    -- figes a la validation de la cloture ; cout unitaire NULL si aucune piece bonne
    cout_matieres          NUMERIC(18, 2),
    cout_revient_unitaire  NUMERIC(18, 4),
    -- dernier refus (remise ou cloture), efface quand l'auteur renvoie en controle
    motif_refus            TEXT,
    refuse_par_id          BIGINT         REFERENCES utilisateur (id),
    version                BIGINT         NOT NULL DEFAULT 0,
    -- principe des 4 yeux sur chacune des deux etapes
    CONSTRAINT ck_of_remise_validateur  CHECK (remise_validee_par_id IS NULL OR remise_validee_par_id <> cree_par_id),
    CONSTRAINT ck_of_cloture_validateur CHECK (cloture_validee_par_id IS NULL OR cloture_validee_par_id <> cloture_saisie_par_id),
    -- 3 EN_COURS, 4 CLOTURE_A_VALIDER, 5 TERMINE : la remise a ete validee
    CONSTRAINT ck_of_remise_validee CHECK (statut_id NOT IN (3, 4, 5) OR remise_validee_par_id IS NOT NULL),
    CONSTRAINT ck_of_cloture_saisie CHECK (statut_id NOT IN (4, 5) OR (cloture_saisie_par_id IS NOT NULL
        AND quantite_bonne IS NOT NULL AND quantite_ratee IS NOT NULL AND main_oeuvre IS NOT NULL)),
    CONSTRAINT ck_of_termine CHECK (statut_id <> 5 OR (cloture_validee_par_id IS NOT NULL AND cout_matieres IS NOT NULL))
);
CREATE INDEX idx_of_article ON ordre_fabrication (article_id);
CREATE INDEX idx_of_ouvrier ON ordre_fabrication (ouvrier_id);
CREATE INDEX idx_of_statut  ON ordre_fabrication (statut_id);

CREATE TABLE ligne_ordre_fabrication (
    id                 BIGSERIAL      PRIMARY KEY,
    ordre_id           BIGINT         NOT NULL REFERENCES ordre_fabrication (id) ON DELETE CASCADE,
    article_id         BIGINT         NOT NULL REFERENCES article (id),
    -- recette figee a la creation de l'ordre
    quantite_par_unite NUMERIC(15, 3) NOT NULL CHECK (quantite_par_unite > 0),
    quantite_remise    NUMERIC(15, 3) NOT NULL CHECK (quantite_remise > 0),
    quantite_rendue    NUMERIC(15, 3) NOT NULL DEFAULT 0 CHECK (quantite_rendue >= 0),
    -- CMUP au moment de la sortie ; NULL tant que la remise n'est pas validee
    cout_unitaire      NUMERIC(18, 4),
    motif_ecart_id     SMALLINT       REFERENCES motif_ecart (id),
    commentaire        VARCHAR(255),
    CONSTRAINT uk_ligne_of UNIQUE (ordre_id, article_id),
    CONSTRAINT ck_ligne_of_rendue CHECK (quantite_rendue <= quantite_remise)
);
CREATE INDEX idx_ligne_of_article ON ligne_ordre_fabrication (article_id);
CREATE INDEX idx_ligne_of_motif   ON ligne_ordre_fabrication (motif_ecart_id);

INSERT INTO type_mouvement (id, code, libelle, couleur) VALUES
    (5, 'SORTIE_FABRICATION', 'Sortie fabrication', 'warning'),
    (6, 'RETOUR_MATIERE',     'Retour matière',     'info'),
    (7, 'ENTREE_FABRICATION', 'Entrée fabrication', 'success');
ALTER TABLE mouvement_stock ADD COLUMN ordre_fabrication_id BIGINT REFERENCES ordre_fabrication (id);
CREATE INDEX idx_mouvement_of ON mouvement_stock (ordre_fabrication_id);

-- Motifs d'ecart propres a la fabrication (liste modifiable, partagee avec les inventaires)
INSERT INTO motif_ecart (code, libelle, commentaire_obligatoire)
SELECT m.code, m.libelle, FALSE
FROM (VALUES
        ('CHUTE_MATIERE',    'Chute ou perte de matière'),
        ('ECONOMIE_MATIERE', 'Économie de matière')
     ) AS m (code, libelle)
WHERE NOT EXISTS (SELECT 1 FROM motif_ecart x WHERE x.code = m.code OR LOWER(x.libelle) = LOWER(m.libelle));

UPDATE role SET description = 'Consulte le stock, gère la fabrication (nomenclatures, ouvriers), ouvre et compte les inventaires.'
WHERE code = 'GESTIONNAIRE_STOCK';
UPDATE role SET description = 'Saisit les opérations soumises à validation (réceptions, ordres de fabrication…).'
WHERE code = 'MAKER';
UPDATE role SET description = 'Valide ou rejette les opérations saisies par d''autres (réceptions, ventes, fabrications, inventaires).'
WHERE code = 'CHECKER';
