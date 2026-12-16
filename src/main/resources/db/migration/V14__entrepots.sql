-- =====================================================================
-- V14 : entrepots (gisement simple, sans zone ni etagere)
--   entrepot        : lieu de stockage. Un seul « principal », propose par defaut dans les saisies.
--                     Desactive au lieu d'etre supprime.
--   stock_entrepot  : quantite d'un article dans un entrepot, en unites de stock
--   transfert       : deplacement immediat d'un entrepot a un autre (TR-2026-0001)
--   ligne_transfert : articles deplaces, en unites de stock
--
-- La table stock garde la quantite TOTALE et le CMUP de l'article (un seul cout par article,
-- quel que soit l'entrepot) : stock.quantite = somme de stock_entrepot.quantite. StockService met
-- a jour les deux ensemble.
--
-- Reprise de l'existant : tout le stock, les mouvements et les documents vont dans
-- « Entrepôt principal » (a renommer dans l'application).
-- =====================================================================

CREATE TABLE entrepot (
    id            BIGSERIAL    PRIMARY KEY,
    nom           VARCHAR(100) NOT NULL,
    adresse       VARCHAR(255),
    principal     BOOLEAN      NOT NULL DEFAULT FALSE,
    actif         BOOLEAN      NOT NULL DEFAULT TRUE,
    date_creation TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_entrepot_principal_actif CHECK (NOT principal OR actif)
);
CREATE UNIQUE INDEX ux_entrepot_nom ON entrepot (LOWER(nom));
-- un seul entrepot principal
CREATE UNIQUE INDEX ux_entrepot_principal ON entrepot (principal) WHERE principal;

INSERT INTO entrepot (nom, principal) VALUES ('Entrepôt principal', TRUE);

-- ===================== Stock par entrepot =====================

CREATE TABLE stock_entrepot (
    id          BIGSERIAL      PRIMARY KEY,
    article_id  BIGINT         NOT NULL REFERENCES article (id),
    entrepot_id BIGINT         NOT NULL REFERENCES entrepot (id),
    quantite    NUMERIC(15, 3) NOT NULL DEFAULT 0 CHECK (quantite >= 0),
    date_maj    TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version     BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT uk_stock_entrepot UNIQUE (article_id, entrepot_id)
);
CREATE INDEX idx_stock_entrepot ON stock_entrepot (entrepot_id);

INSERT INTO stock_entrepot (article_id, entrepot_id, quantite, date_maj)
SELECT s.article_id, e.id, s.quantite, s.date_maj FROM stock s CROSS JOIN entrepot e WHERE e.principal;

-- ===================== Transferts =====================

CREATE TABLE transfert (
    id             BIGSERIAL   PRIMARY KEY,
    numero         VARCHAR(20) NOT NULL UNIQUE,
    date_transfert DATE        NOT NULL,
    source_id      BIGINT      NOT NULL REFERENCES entrepot (id),
    destination_id BIGINT      NOT NULL REFERENCES entrepot (id),
    observations   TEXT,
    saisi_par_id   BIGINT      NOT NULL REFERENCES utilisateur (id),
    date_creation  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_transfert_entrepots CHECK (source_id <> destination_id)
);
CREATE INDEX idx_transfert_source      ON transfert (source_id);
CREATE INDEX idx_transfert_destination ON transfert (destination_id);

CREATE TABLE ligne_transfert (
    id           BIGSERIAL      PRIMARY KEY,
    transfert_id BIGINT         NOT NULL REFERENCES transfert (id) ON DELETE CASCADE,
    article_id   BIGINT         NOT NULL REFERENCES article (id),
    quantite     NUMERIC(15, 3) NOT NULL CHECK (quantite > 0),
    CONSTRAINT uk_ligne_transfert UNIQUE (transfert_id, article_id)
);
CREATE INDEX idx_ligne_transfert_article ON ligne_transfert (article_id);

-- ===================== Mouvements =====================

INSERT INTO type_mouvement (id, code, libelle, couleur) VALUES
    (8, 'TRANSFERT_SORTIE', 'Transfert (sortie)', 'dark'),
    (9, 'TRANSFERT_ENTREE', 'Transfert (entrée)', 'info');

-- quantite_apres reste la quantite totale de l'article ; quantite_apres_entrepot, celle de l'entrepot
ALTER TABLE mouvement_stock
    ADD COLUMN entrepot_id             BIGINT REFERENCES entrepot (id),
    ADD COLUMN quantite_apres_entrepot NUMERIC(15, 3),
    ADD COLUMN transfert_id            BIGINT REFERENCES transfert (id);
UPDATE mouvement_stock
SET entrepot_id = (SELECT id FROM entrepot WHERE principal), quantite_apres_entrepot = quantite_apres;
ALTER TABLE mouvement_stock
    ALTER COLUMN entrepot_id SET NOT NULL,
    ALTER COLUMN quantite_apres_entrepot SET NOT NULL;
CREATE INDEX idx_mouvement_entrepot  ON mouvement_stock (entrepot_id);
CREATE INDEX idx_mouvement_transfert ON mouvement_stock (transfert_id);

-- ===================== Documents =====================

-- reception : ou la marchandise est rangee ; vente : d'ou elle sort ; avoir : ou elle revient
ALTER TABLE reception ADD COLUMN entrepot_id BIGINT REFERENCES entrepot (id);
ALTER TABLE vente     ADD COLUMN entrepot_id BIGINT REFERENCES entrepot (id);
ALTER TABLE avoir     ADD COLUMN entrepot_id BIGINT REFERENCES entrepot (id);
-- ordre : entrepot des matieres (sortie et retour), puis entrepot des produits finis, choisi a la cloture
ALTER TABLE ordre_fabrication
    ADD COLUMN entrepot_id         BIGINT REFERENCES entrepot (id),
    ADD COLUMN entrepot_produit_id BIGINT REFERENCES entrepot (id);

UPDATE reception SET entrepot_id = (SELECT id FROM entrepot WHERE principal);
UPDATE vente     SET entrepot_id = (SELECT id FROM entrepot WHERE principal);
UPDATE avoir     SET entrepot_id = (SELECT id FROM entrepot WHERE principal);
UPDATE ordre_fabrication SET entrepot_id = (SELECT id FROM entrepot WHERE principal);
UPDATE ordre_fabrication SET entrepot_produit_id = entrepot_id WHERE quantite_bonne IS NOT NULL;

ALTER TABLE reception         ALTER COLUMN entrepot_id SET NOT NULL;
ALTER TABLE vente             ALTER COLUMN entrepot_id SET NOT NULL;
ALTER TABLE avoir             ALTER COLUMN entrepot_id SET NOT NULL;
ALTER TABLE ordre_fabrication ALTER COLUMN entrepot_id SET NOT NULL;
-- 4 CLOTURE_A_VALIDER, 5 TERMINE
ALTER TABLE ordre_fabrication ADD CONSTRAINT ck_of_entrepot_produit
    CHECK (statut_id NOT IN (4, 5) OR entrepot_produit_id IS NOT NULL);

CREATE INDEX idx_reception_entrepot ON reception (entrepot_id);
CREATE INDEX idx_vente_entrepot     ON vente (entrepot_id);
CREATE INDEX idx_avoir_entrepot     ON avoir (entrepot_id);
CREATE INDEX idx_of_entrepot        ON ordre_fabrication (entrepot_id);
CREATE INDEX idx_of_entrepot_produit ON ordre_fabrication (entrepot_produit_id);

UPDATE role SET description = 'Consulte le stock, gère les entrepôts, les transferts et la fabrication, ouvre et compte les inventaires.'
WHERE code = 'GESTIONNAIRE_STOCK';
