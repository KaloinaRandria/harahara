-- =====================================================================
-- V6 : socle du stock (prerequis des ventes)
--   type_mouvement  : valeur SYSTEME, nature d'un mouvement (le sens est fige dans le code)
--   stock           : quantite et cout moyen pondere (CMUP) par article, dans l'unite de stock
--   mouvement_stock : trace immuable de chaque entree / sortie (document d'origine)
--
-- Le stock ne bouge QU'A LA VALIDATION d'un document (vente, plus tard reception,
-- fabrication, inventaire), toujours par StockService. Tout est en Ariary.
-- Les liens vers les documents (vente_id...) sont ajoutes avec leurs modules.
-- =====================================================================

CREATE TABLE type_mouvement (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO type_mouvement (id, code, libelle, couleur) VALUES
    (1, 'STOCK_INITIAL', 'Stock initial',  'secondary'),
    (2, 'SORTIE_VENTE',  'Sortie vente',   'danger'),
    (3, 'RETOUR_VENTE',  'Retour client',  'success');

CREATE TABLE stock (
    id        BIGSERIAL      PRIMARY KEY,
    article_id BIGINT        NOT NULL UNIQUE REFERENCES article (id),
    -- en unites de stock (pieces, kg...) ; jamais negative
    quantite  NUMERIC(15, 3) NOT NULL DEFAULT 0 CHECK (quantite >= 0),
    -- cout moyen unitaire pondere en Ariary, par unite de stock
    cmup      NUMERIC(18, 4) NOT NULL DEFAULT 0 CHECK (cmup >= 0),
    date_maj  TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version   BIGINT         NOT NULL DEFAULT 0
);

CREATE TABLE mouvement_stock (
    id                BIGSERIAL      PRIMARY KEY,
    article_id        BIGINT         NOT NULL REFERENCES article (id),
    type_mouvement_id SMALLINT       NOT NULL REFERENCES type_mouvement (id),
    -- toujours positive, le sens est donne par le type ; en unites de stock
    quantite          NUMERIC(15, 3) NOT NULL CHECK (quantite > 0),
    cout_unitaire     NUMERIC(18, 4) NOT NULL,
    quantite_apres    NUMERIC(15, 3) NOT NULL,
    cmup_apres        NUMERIC(18, 4) NOT NULL,
    -- numero du document d'origine (FV-2026-0001...) ou libelle (STOCK-INITIAL)
    reference         VARCHAR(50)    NOT NULL,
    utilisateur_id    BIGINT         NOT NULL REFERENCES utilisateur (id),
    date_mouvement    TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_mouvement_article ON mouvement_stock (article_id, date_mouvement);
CREATE INDEX idx_mouvement_type    ON mouvement_stock (type_mouvement_id);
