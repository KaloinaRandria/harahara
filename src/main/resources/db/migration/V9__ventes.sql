-- =====================================================================
-- V9 : ventes (factures FV)
--
-- Cycle : BROUILLON --(vendeur valide)--> VALIDEE (facture FV-AAAA-NNNN)
--                    \--> A_VALIDER si remise > plafond vendeur ou prix (ramene a
--                         l'unite de stock) < CMUP
--                              --(CHECKER approuve)--> VALIDEE
--                              --(CHECKER refuse)----> BROUILLON
--
--  - numero de facture attribue a la validation seulement (suite continue)
--  - vente a la piece OU au conditionnement, ligne par ligne : la ligne fige l'unite
--    vendue et la contenance (1 a la piece, 100 au paquet de 100) ; la sortie de stock
--    vaut quantite x contenance, en unites de stock
--  - prix catalogue, remise et CMUP figes sur la ligne ; une facture validee ne se
--    modifie ni ne se supprime (correction par avoir)
-- =====================================================================

CREATE TABLE statut_vente (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO statut_vente (id, code, libelle, couleur) VALUES
    (1, 'BROUILLON', 'Brouillon', 'secondary'),
    (2, 'A_VALIDER', 'À valider', 'warning'),
    (3, 'VALIDEE',   'Validée',   'success');

CREATE TABLE vente (
    id                   BIGSERIAL      PRIMARY KEY,
    -- NULL tant que la vente n'est pas validee
    numero               VARCHAR(20)    UNIQUE,
    client_id            BIGINT         NOT NULL REFERENCES client (id),
    date_vente           DATE           NOT NULL DEFAULT CURRENT_DATE,
    statut_id            SMALLINT       NOT NULL REFERENCES statut_vente (id),
    -- taux de TVA copie du parametre a la saisie
    taux_tva             NUMERIC(5, 2)  NOT NULL,
    total_brut_ht        NUMERIC(18, 2) NOT NULL DEFAULT 0,
    total_remise         NUMERIC(18, 2) NOT NULL DEFAULT 0,
    total_ht             NUMERIC(18, 2) NOT NULL DEFAULT 0,
    total_tva            NUMERIC(18, 2) NOT NULL DEFAULT 0,
    total_ttc            NUMERIC(18, 2) NOT NULL DEFAULT 0,
    -- figes a la validation (CMUP du moment)
    cout_total           NUMERIC(18, 2),
    marge_totale         NUMERIC(18, 2),
    observations         TEXT,
    -- pourquoi la vente demande un controle, et la reponse du controleur
    motif_controle       TEXT,
    commentaire_controle TEXT,
    vendeur_id           BIGINT         NOT NULL REFERENCES utilisateur (id),
    controleur_id        BIGINT         REFERENCES utilisateur (id),
    date_creation        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    date_controle        TIMESTAMP,
    date_validation      TIMESTAMP,
    version              BIGINT         NOT NULL DEFAULT 0,
    -- statut 3 = VALIDEE : numero attribue si et seulement si validee
    CONSTRAINT ck_vente_numero CHECK ((statut_id = 3) = (numero IS NOT NULL)),
    CONSTRAINT ck_vente_controleur CHECK (controleur_id IS NULL OR controleur_id <> vendeur_id)
);

CREATE INDEX idx_vente_client ON vente (client_id);
CREATE INDEX idx_vente_statut ON vente (statut_id);
CREATE INDEX idx_vente_date   ON vente (date_vente);

CREATE TABLE ligne_vente (
    id                 BIGSERIAL      PRIMARY KEY,
    vente_id           BIGINT         NOT NULL REFERENCES vente (id) ON DELETE CASCADE,
    article_id         BIGINT         NOT NULL REFERENCES article (id),
    -- unite vendue : unite de stock, ou conditionnement (paquet)
    unite_vente_id     SMALLINT       NOT NULL REFERENCES unite (id),
    -- unites de stock par unite vendue (1 a la piece, 100 au paquet de 100)
    quantite_par_unite NUMERIC(15, 3) NOT NULL DEFAULT 1 CHECK (quantite_par_unite > 0),
    -- dans l'unite vendue
    quantite           NUMERIC(15, 3) NOT NULL CHECK (quantite > 0),
    -- prix catalogue HT de l'unite vendue au moment de la saisie
    prix_catalogue_ht  NUMERIC(18, 2) NOT NULL CHECK (prix_catalogue_ht > 0),
    remise_pct         NUMERIC(5, 2)  NOT NULL DEFAULT 0 CHECK (remise_pct >= 0 AND remise_pct <= 100),
    -- prix net de l'unite vendue apres remise
    prix_unitaire_ht   NUMERIC(18, 2) NOT NULL CHECK (prix_unitaire_ht > 0),
    montant_ht         NUMERIC(18, 2) NOT NULL,
    -- CMUP de l'unite de STOCK fige a la validation
    cout_unitaire      NUMERIC(18, 4),
    -- un article peut figurer deux fois : une ligne a la piece, une au paquet
    CONSTRAINT uk_ligne_vente_article_unite UNIQUE (vente_id, article_id, unite_vente_id)
);

CREATE INDEX idx_ligne_vente_article ON ligne_vente (article_id);
CREATE INDEX idx_ligne_vente_unite   ON ligne_vente (unite_vente_id);

-- Les sorties de stock referencent la vente
ALTER TABLE mouvement_stock ADD COLUMN vente_id BIGINT REFERENCES vente (id);
CREATE INDEX idx_mouvement_vente ON mouvement_stock (vente_id);
