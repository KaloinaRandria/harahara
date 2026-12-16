-- =====================================================================
-- V15 : inventaires physiques, UN ENTREPOT A LA FOIS (INV-2026-0001)
--
--   EN_COMPTAGE --(le compteur termine)--> A_VALIDER --(CHECKER valide)--> VALIDE
--        ^                                     |
--        +----------(CHECKER rejette)----------+      (recomptage demande)
--   EN_COMPTAGE / A_VALIDER --(annulation)--> ANNULE
--
--  - quantite theorique et CMUP FIGES a l'ouverture (photo du stock de l'entrepot)
--  - comptage A L'AVEUGLE : le compteur ne voit pas la quantite theorique
--  - articles GELES dans cet entrepot tant que l'inventaire est ouvert ; les autres entrepots
--    continuent de travailler
--  - chaque ecart doit etre justifie (motif_ecart) avant la validation
--  - 4 yeux : le validateur n'a ni ouvert ni compte l'inventaire
--  - la validation cree des mouvements AJUSTEMENT_POSITIF / NEGATIF au CMUP, sans le modifier
-- =====================================================================

CREATE TABLE type_inventaire (
    id          SMALLINT     PRIMARY KEY,
    code        VARCHAR(30)  NOT NULL UNIQUE,
    libelle     VARCHAR(60)  NOT NULL,
    couleur     VARCHAR(20)  NOT NULL,
    description VARCHAR(200)
);
INSERT INTO type_inventaire (id, code, libelle, couleur, description) VALUES
    (1, 'COMPLET',  'Complet',  'primary', 'Tous les articles de l''entrepôt — inventaire annuel de clôture'),
    (2, 'TOURNANT', 'Tournant', 'info',    'Quelques articles à la fois, tout au long de l''année');

CREATE TABLE statut_inventaire (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO statut_inventaire (id, code, libelle, couleur) VALUES
    (1, 'EN_COMPTAGE', 'En comptage', 'info'),
    (2, 'A_VALIDER',   'À valider',   'warning'),
    (3, 'VALIDE',      'Validé',      'success'),
    (4, 'ANNULE',      'Annulé',      'secondary');

CREATE TABLE inventaire (
    id                 BIGSERIAL   PRIMARY KEY,
    numero             VARCHAR(20) NOT NULL UNIQUE,
    type_inventaire_id SMALLINT    NOT NULL REFERENCES type_inventaire (id),
    entrepot_id        BIGINT      NOT NULL REFERENCES entrepot (id),
    date_inventaire    DATE        NOT NULL,
    statut_id          SMALLINT    NOT NULL REFERENCES statut_inventaire (id),
    observations       TEXT,
    cree_par_id        BIGINT      NOT NULL REFERENCES utilisateur (id),
    date_creation      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- dernier utilisateur ayant saisi des quantites, et fin du comptage
    compte_par_id      BIGINT      REFERENCES utilisateur (id),
    date_soumission    TIMESTAMP,
    -- dernier rejet (recomptage demande)
    motif_rejet        TEXT,
    rejete_par_id      BIGINT      REFERENCES utilisateur (id),
    date_rejet         TIMESTAMP,
    valide_par_id      BIGINT      REFERENCES utilisateur (id),
    date_validation    TIMESTAMP,
    motif_annulation   TEXT,
    annule_par_id      BIGINT      REFERENCES utilisateur (id),
    date_annulation    TIMESTAMP,
    version            BIGINT      NOT NULL DEFAULT 0,
    -- principe des 4 yeux, garanti aussi par la base
    CONSTRAINT ck_inventaire_validateur CHECK (
        valide_par_id IS NULL
        OR (valide_par_id <> cree_par_id AND valide_par_id IS DISTINCT FROM compte_par_id)),
    -- statut 3 = VALIDE : toujours un validateur
    CONSTRAINT ck_inventaire_valide CHECK (statut_id <> 3 OR valide_par_id IS NOT NULL)
);
CREATE INDEX idx_inventaire_statut   ON inventaire (statut_id);
CREATE INDEX idx_inventaire_entrepot ON inventaire (entrepot_id);

CREATE TABLE ligne_inventaire (
    id                 BIGSERIAL      PRIMARY KEY,
    inventaire_id      BIGINT         NOT NULL REFERENCES inventaire (id) ON DELETE CASCADE,
    article_id         BIGINT         NOT NULL REFERENCES article (id),
    -- photo du stock de l'entrepot a l'ouverture
    quantite_theorique NUMERIC(15, 3) NOT NULL,
    cmup               NUMERIC(18, 4) NOT NULL,
    -- NULL tant que l'article n'a pas ete compte
    quantite_comptee   NUMERIC(15, 3) CHECK (quantite_comptee >= 0),
    motif_ecart_id     SMALLINT       REFERENCES motif_ecart (id),
    commentaire        VARCHAR(255),
    CONSTRAINT uk_ligne_inventaire UNIQUE (inventaire_id, article_id)
);
CREATE INDEX idx_ligne_inventaire_article ON ligne_inventaire (article_id);
CREATE INDEX idx_ligne_inventaire_motif   ON ligne_inventaire (motif_ecart_id);

INSERT INTO type_mouvement (id, code, libelle, couleur) VALUES
    (10, 'AJUSTEMENT_POSITIF', 'Ajustement + (inventaire)', 'success'),
    (11, 'AJUSTEMENT_NEGATIF', 'Ajustement − (inventaire)', 'danger');
ALTER TABLE mouvement_stock ADD COLUMN inventaire_id BIGINT REFERENCES inventaire (id);
CREATE INDEX idx_mouvement_inventaire ON mouvement_stock (inventaire_id);
