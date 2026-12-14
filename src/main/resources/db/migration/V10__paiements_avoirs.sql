-- =====================================================================
-- V10 : paiements et avoirs (phase 4 du module Ventes)
--   statut_paiement : valeur SYSTEME calculee (jamais stockee) : non payee, partielle,
--                     payee, soldee par avoir. La table ne sert qu'aux libelles et couleurs.
--   paiement        : encaissements d'une facture (plusieurs possibles), mode issu du
--                     referentiel mode_paiement. Une erreur se corrige par annulation
--                     tracee avec motif, jamais par suppression.
--   avoir           : AV-AAAA-NNNN, credite tout ou partie d'une facture validee
--                     (retour de marchandise ou geste commercial).
--   ligne_avoir     : quantite creditee par ligne de facture, DANS L'UNITE DE LA LIGNE
--                     (pieces ou paquets) ; retour en stock au choix, en unites de stock.
--
-- Reste a payer d'une facture = total TTC - avoirs TTC - paiements non annules.
-- =====================================================================

CREATE TABLE statut_paiement (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO statut_paiement (id, code, libelle, couleur) VALUES
    (1, 'NON_PAYEE',        'Non payée',           'danger'),
    (2, 'PARTIELLE',        'Partiellement payée', 'warning'),
    (3, 'PAYEE',            'Payée',               'success'),
    (4, 'SOLDEE_PAR_AVOIR', 'Soldée par avoir',    'secondary');

-- Cumuls sur la facture (mis a jour par l'application, facture verrouillee)
ALTER TABLE vente ADD COLUMN montant_paye   NUMERIC(18, 2) NOT NULL DEFAULT 0 CHECK (montant_paye >= 0);
ALTER TABLE vente ADD COLUMN montant_avoirs NUMERIC(18, 2) NOT NULL DEFAULT 0 CHECK (montant_avoirs >= 0);

-- Quantite deja creditee, dans l'unite de la ligne
ALTER TABLE ligne_vente ADD COLUMN quantite_avoir NUMERIC(15, 3) NOT NULL DEFAULT 0;
ALTER TABLE ligne_vente ADD CONSTRAINT ck_ligne_vente_avoir CHECK (quantite_avoir >= 0 AND quantite_avoir <= quantite);

CREATE TABLE paiement (
    id               BIGSERIAL      PRIMARY KEY,
    vente_id         BIGINT         NOT NULL REFERENCES vente (id),
    date_paiement    DATE           NOT NULL,
    montant          NUMERIC(18, 2) NOT NULL CHECK (montant > 0),
    mode_paiement_id SMALLINT       NOT NULL REFERENCES mode_paiement (id),
    -- n° de transaction mobile money, de cheque ou de virement
    reference        VARCHAR(100),
    saisi_par_id     BIGINT         NOT NULL REFERENCES utilisateur (id),
    date_saisie      TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    annule           BOOLEAN        NOT NULL DEFAULT FALSE,
    motif_annulation VARCHAR(255),
    annule_par_id    BIGINT         REFERENCES utilisateur (id),
    date_annulation  TIMESTAMP,
    CONSTRAINT ck_paiement_annulation CHECK (NOT annule OR (motif_annulation IS NOT NULL AND annule_par_id IS NOT NULL))
);

CREATE INDEX idx_paiement_vente ON paiement (vente_id);
CREATE INDEX idx_paiement_mode  ON paiement (mode_paiement_id);

CREATE TABLE avoir (
    id            BIGSERIAL      PRIMARY KEY,
    numero        VARCHAR(20)    NOT NULL UNIQUE,
    vente_id      BIGINT         NOT NULL REFERENCES vente (id),
    date_avoir    DATE           NOT NULL,
    motif         VARCHAR(255)   NOT NULL,
    taux_tva      NUMERIC(5, 2)  NOT NULL,
    total_ht      NUMERIC(18, 2) NOT NULL,
    total_tva     NUMERIC(18, 2) NOT NULL,
    total_ttc     NUMERIC(18, 2) NOT NULL,
    -- cout (CMUP fige sur la facture) des quantites creditees : corrige la marge
    cout_total    NUMERIC(18, 2) NOT NULL,
    saisi_par_id  BIGINT         NOT NULL REFERENCES utilisateur (id),
    date_creation TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_avoir_vente ON avoir (vente_id);

CREATE TABLE ligne_avoir (
    id             BIGSERIAL      PRIMARY KEY,
    avoir_id       BIGINT         NOT NULL REFERENCES avoir (id) ON DELETE CASCADE,
    ligne_vente_id BIGINT         NOT NULL REFERENCES ligne_vente (id),
    quantite       NUMERIC(15, 3) NOT NULL CHECK (quantite > 0),
    montant_ht     NUMERIC(18, 2) NOT NULL,
    retour_stock   BOOLEAN        NOT NULL
);

CREATE INDEX idx_ligne_avoir_ligne_vente ON ligne_avoir (ligne_vente_id);

-- Les retours en stock referencent l'avoir
ALTER TABLE mouvement_stock ADD COLUMN avoir_id BIGINT REFERENCES avoir (id);
