-- =====================================================================
-- V7 : prix de vente des articles
--   prix_vente_ht                 : prix d'une unite de stock (piece, kg...) ;
--                                   NULL = article pas encore vendable
--   prix_vente_conditionnement_ht : prix du conditionnement (paquet) ; facultatif,
--                                   NULL = prix unitaire x contenance (sinon prix de gros)
--   historique_prix_vente         : chaque changement de prix (ancien / nouveau,
--                                   unite concernee, CMUP du moment, motif, auteur)
--
-- Le conditionnement de l'article (unite_achat_id + quantite_par_unite_achat) est
-- obligatoire a l'achat et au choix a la vente, ligne par ligne. Les colonnes gardent
-- leur nom (une migration appliquee ne se modifie pas) : seul l'ecran dit « Conditionnement ».
-- =====================================================================

ALTER TABLE article
    ADD COLUMN prix_vente_ht                 NUMERIC(18, 2) CHECK (prix_vente_ht > 0),
    ADD COLUMN prix_vente_conditionnement_ht NUMERIC(18, 2) CHECK (prix_vente_conditionnement_ht > 0),
    -- prix du paquet : seulement si l'article a un conditionnement, et avec un prix a l'unite
    ADD CONSTRAINT ck_article_prix_conditionnement CHECK (
        prix_vente_conditionnement_ht IS NULL
        OR (unite_achat_id IS NOT NULL AND prix_vente_ht IS NOT NULL));

CREATE TABLE historique_prix_vente (
    id             BIGSERIAL      PRIMARY KEY,
    article_id     BIGINT         NOT NULL REFERENCES article (id),
    -- unite du prix modifie : unite de stock, ou conditionnement (paquet)
    unite_id       SMALLINT       NOT NULL REFERENCES unite (id),
    ancien_prix    NUMERIC(18, 2),
    nouveau_prix   NUMERIC(18, 2),
    -- CMUP de l'unite de stock au moment du changement (NULL si jamais en stock)
    cmup           NUMERIC(18, 4),
    motif          VARCHAR(255),
    utilisateur_id BIGINT         NOT NULL REFERENCES utilisateur (id),
    date_changement TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_historique_prix_change CHECK (ancien_prix IS DISTINCT FROM nouveau_prix)
);

CREATE INDEX idx_historique_prix_article ON historique_prix_vente (article_id, date_changement);
