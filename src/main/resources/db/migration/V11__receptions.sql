-- =====================================================================
-- V11 : receptions des commandes d'achat (bons de reception BR)
--   statut_reception : valeur SYSTEME (A_VALIDER -> VALIDEE, ou REJETEE -> corrigee -> A_VALIDER)
--   reception        : un arrivage d'une commande. Saisi par un MAKER, valide ou rejete
--                      par un CHECKER (personne differente).
--   ligne_reception  : quantites recues (bon etat) et refusees, DANS L'UNITE DE LA COMMANDE
--                      (paquets si l'article est conditionne).
--
-- Le stock ne bouge QU'A LA VALIDATION : quantite recue x contenance, au cout
-- prix unitaire / contenance, les deux etant figes sur la ligne de commande.
-- =====================================================================

CREATE TABLE statut_reception (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO statut_reception (id, code, libelle, couleur) VALUES
    (1, 'A_VALIDER', 'À valider', 'warning'),
    (2, 'VALIDEE',   'Validée',   'success'),
    (3, 'REJETEE',   'Rejetée',   'danger');

CREATE TABLE reception (
    id              BIGSERIAL   PRIMARY KEY,
    numero          VARCHAR(20) NOT NULL UNIQUE,
    commande_id     BIGINT      NOT NULL REFERENCES commande_achat (id),
    date_reception  DATE        NOT NULL,
    statut_id       SMALLINT    NOT NULL REFERENCES statut_reception (id),
    observations    TEXT,
    motif_rejet     TEXT,
    saisi_par_id    BIGINT      NOT NULL REFERENCES utilisateur (id),
    date_saisie     TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- controleur : celui qui a valide ou rejete
    valide_par_id   BIGINT      REFERENCES utilisateur (id),
    date_validation TIMESTAMP,
    version         BIGINT      NOT NULL DEFAULT 0,
    -- principe des 4 yeux, garanti aussi par la base
    CONSTRAINT ck_reception_validateur CHECK (valide_par_id IS NULL OR valide_par_id <> saisi_par_id),
    -- statut 2 = VALIDEE : toujours un validateur
    CONSTRAINT ck_reception_validee CHECK (statut_id <> 2 OR valide_par_id IS NOT NULL)
);

CREATE INDEX idx_reception_commande ON reception (commande_id);
CREATE INDEX idx_reception_statut   ON reception (statut_id);

CREATE TABLE ligne_reception (
    id                BIGSERIAL      PRIMARY KEY,
    reception_id      BIGINT         NOT NULL REFERENCES reception (id) ON DELETE CASCADE,
    ligne_commande_id BIGINT         NOT NULL REFERENCES ligne_commande_achat (id),
    quantite_recue    NUMERIC(15, 3) NOT NULL DEFAULT 0 CHECK (quantite_recue >= 0),
    quantite_refusee  NUMERIC(15, 3) NOT NULL DEFAULT 0 CHECK (quantite_refusee >= 0),
    commentaire       VARCHAR(255),
    CONSTRAINT uk_ligne_reception UNIQUE (reception_id, ligne_commande_id)
);

CREATE INDEX idx_ligne_reception_commande ON ligne_reception (ligne_commande_id);

-- Les entrees en stock referencent la reception
INSERT INTO type_mouvement (id, code, libelle, couleur) VALUES
    (4, 'ENTREE_ACHAT', 'Entrée achat', 'primary');
ALTER TABLE mouvement_stock ADD COLUMN reception_id BIGINT REFERENCES reception (id);
CREATE INDEX idx_mouvement_reception ON mouvement_stock (reception_id);
