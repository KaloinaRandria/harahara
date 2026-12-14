-- =====================================================================
-- V4 : catalogue des articles
--   numerotation  : compteurs de numeros par prefixe et par annee
--                   (CA-2026-0001 ; annee = 0 pour les compteurs uniques ART-0001)
--   type_article  : valeur SYSTEME (matiere premiere, produit fini, negoce)
--   article       : unite de stock (= unite de vente) + conditionnement d'achat facultatif
--
-- Conditionnement d'achat : certains articles s'achetent obligatoirement par
-- paquet mais se vendent a la piece. unite_achat_id + quantite_par_unite_achat
-- (ex. 1 paquet = 100 pieces) sont renseignes ensemble ou pas du tout.
-- =====================================================================

CREATE TABLE numerotation (
    prefixe VARCHAR(10) NOT NULL,
    annee   INTEGER     NOT NULL,
    dernier INTEGER     NOT NULL,
    PRIMARY KEY (prefixe, annee)
);

INSERT INTO unite (code, libelle) VALUES ('PAQUET', 'Paquet');

CREATE TABLE type_article (
    id          SMALLINT     PRIMARY KEY,
    code        VARCHAR(30)  NOT NULL UNIQUE,
    libelle     VARCHAR(60)  NOT NULL,
    couleur     VARCHAR(20)  NOT NULL,
    description VARCHAR(200)
);
INSERT INTO type_article (id, code, libelle, couleur, description) VALUES
    (1, 'MATIERE_PREMIERE', 'Matière première', 'warning', 'Achetée puis consommée par la fabrication'),
    (2, 'PRODUIT_FINI',     'Produit fini',     'success', 'Fabriqué puis vendu ; jamais acheté'),
    (3, 'NEGOCE',           'Négoce',           'info',    'Acheté puis revendu tel quel');

CREATE TABLE article (
    id                       BIGSERIAL      PRIMARY KEY,
    reference                VARCHAR(50)    NOT NULL UNIQUE,
    designation              VARCHAR(200)   NOT NULL,
    type_article_id          SMALLINT       NOT NULL REFERENCES type_article (id),
    -- unite de stock, qui est aussi l'unite de vente
    unite_id                 SMALLINT       NOT NULL REFERENCES unite (id),
    -- conditionnement d'achat obligatoire (ex. PAQUET de 100 pieces) ; NULL = achat dans l'unite de stock
    unite_achat_id           SMALLINT       REFERENCES unite (id),
    quantite_par_unite_achat NUMERIC(15, 3),
    description              TEXT,
    actif                    BOOLEAN        NOT NULL DEFAULT TRUE,
    date_creation            TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    date_modification        TIMESTAMP,
    CONSTRAINT ck_article_conditionnement CHECK (
        (unite_achat_id IS NULL AND quantite_par_unite_achat IS NULL)
        OR (unite_achat_id IS NOT NULL AND quantite_par_unite_achat > 1)),
    CONSTRAINT ck_article_conditionnement_unite CHECK (unite_achat_id IS NULL OR unite_achat_id <> unite_id),
    -- un produit fini n'est jamais achete (type_article 2 = PRODUIT_FINI)
    CONSTRAINT ck_article_produit_fini_sans_achat CHECK (type_article_id <> 2 OR unite_achat_id IS NULL)
);

CREATE INDEX idx_article_type  ON article (type_article_id);
CREATE INDEX idx_article_unite ON article (unite_id);
CREATE INDEX idx_article_unite_achat ON article (unite_achat_id);
