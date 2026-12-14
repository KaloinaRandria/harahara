-- =====================================================================
-- V5 : fournisseurs locaux et commandes d'achat
--   fournisseur           : fournisseurs malgaches (pas de pays ni de devise)
--   statut_commande       : valeur SYSTEME (cycle de vie de la commande)
--   commande_achat        : en-tete, montants en Ariary (pas de devise ni de taux)
--   ligne_commande_achat  : article commande dans son unite d'achat ; le
--                           conditionnement est fige sur la ligne (unite et contenance)
--                           pour qu'un changement sur l'article ne modifie pas
--                           les commandes passees. quantite_recue (meme unite que la
--                           quantite commandee) sera alimentee par les receptions.
-- =====================================================================

CREATE TABLE fournisseur (
    id            BIGSERIAL    PRIMARY KEY,
    nom           VARCHAR(150) NOT NULL,
    contact       VARCHAR(150),
    telephone     VARCHAR(50),
    email         VARCHAR(150),
    adresse       VARCHAR(255),
    nif           VARCHAR(30),
    stat          VARCHAR(30),
    actif         BOOLEAN      NOT NULL DEFAULT TRUE,
    date_creation TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX ux_fournisseur_nom ON fournisseur (LOWER(nom));

CREATE TABLE statut_commande (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO statut_commande (id, code, libelle, couleur) VALUES
    (1, 'BROUILLON',           'Brouillon',           'secondary'),
    (2, 'COMMANDEE',           'Commandée',           'primary'),
    (3, 'PARTIELLEMENT_RECUE', 'Partiellement reçue', 'warning'),
    (4, 'RECUE',               'Reçue',               'success'),
    (5, 'CLOTUREE',            'Clôturée',            'dark'),
    (6, 'ANNULEE',             'Annulée',             'danger');

CREATE TABLE commande_achat (
    id                    BIGSERIAL      PRIMARY KEY,
    numero                VARCHAR(20)    NOT NULL UNIQUE,
    fournisseur_id        BIGINT         NOT NULL REFERENCES fournisseur (id),
    date_commande         DATE           NOT NULL,
    date_livraison_prevue DATE           NOT NULL,
    -- total des lignes en Ariary, recalcule a chaque enregistrement
    montant_total         NUMERIC(20, 2) NOT NULL DEFAULT 0,
    statut_id             SMALLINT       NOT NULL REFERENCES statut_commande (id),
    observations          TEXT,
    cree_par_id           BIGINT         NOT NULL REFERENCES utilisateur (id),
    date_creation         TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    date_modification     TIMESTAMP,
    version               BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT ck_commande_dates CHECK (date_livraison_prevue >= date_commande)
);

CREATE INDEX idx_commande_achat_fournisseur ON commande_achat (fournisseur_id);
CREATE INDEX idx_commande_achat_statut      ON commande_achat (statut_id);
CREATE INDEX idx_commande_achat_date        ON commande_achat (date_commande);

CREATE TABLE ligne_commande_achat (
    id                 BIGSERIAL      PRIMARY KEY,
    commande_id        BIGINT         NOT NULL REFERENCES commande_achat (id) ON DELETE CASCADE,
    article_id         BIGINT         NOT NULL REFERENCES article (id),
    -- unite dans laquelle la quantite est commandee (paquet, ou unite de stock)
    unite_commande_id  SMALLINT       NOT NULL REFERENCES unite (id),
    -- nombre d'unites de stock par unite commandee (1 sans conditionnement)
    quantite_par_unite NUMERIC(15, 3) NOT NULL DEFAULT 1 CHECK (quantite_par_unite > 0),
    quantite_commandee NUMERIC(15, 3) NOT NULL CHECK (quantite_commandee > 0),
    -- prix d'une unite commandee (prix du paquet si conditionnement), en Ariary HT
    prix_unitaire      NUMERIC(18, 2) NOT NULL CHECK (prix_unitaire >= 0),
    quantite_recue     NUMERIC(15, 3) NOT NULL DEFAULT 0 CHECK (quantite_recue >= 0),
    CONSTRAINT uk_ligne_commande_article UNIQUE (commande_id, article_id)
);

CREATE INDEX idx_ligne_commande_article ON ligne_commande_achat (article_id);
