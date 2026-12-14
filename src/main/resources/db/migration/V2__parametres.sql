-- =====================================================================
-- V2 : parametres generaux (une seule ligne, id = 1)
--   TVA (0 % = entreprise non assujettie : ni TVA ni HT/TTC affiches),
--   remise maximale accordee par un vendeur sans validation,
--   identite de la societe imprimee sur les factures.
-- =====================================================================

CREATE TABLE parametre (
    id                 INTEGER       PRIMARY KEY CHECK (id = 1),
    taux_tva           NUMERIC(5, 2) NOT NULL DEFAULT 20 CHECK (taux_tva >= 0 AND taux_tva <= 100),
    remise_max_vendeur NUMERIC(5, 2) NOT NULL DEFAULT 10 CHECK (remise_max_vendeur >= 0 AND remise_max_vendeur <= 100),
    raison_sociale     VARCHAR(150)  NOT NULL,
    adresse            VARCHAR(255),
    telephone          VARCHAR(50),
    email              VARCHAR(150),
    nif                VARCHAR(50),
    stat               VARCHAR(50),
    rcs                VARCHAR(50),
    mentions_facture   TEXT,
    date_modification  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version            BIGINT        NOT NULL DEFAULT 0
);

INSERT INTO parametre (id, taux_tva, remise_max_vendeur, raison_sociale, mentions_facture)
VALUES (1, 20, 10, 'Harahara', 'Merci de votre confiance. Marchandises vendues non reprises sauf défaut constaté à la livraison.');
