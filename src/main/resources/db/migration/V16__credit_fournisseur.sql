-- =====================================================================
-- V16 : credit fournisseur (module 6)
--   fournisseur.delai_paiement_jours : 0 = au comptant ; plafond_credit facultatif
--   commande_achat.delai_paiement_jours : recopie du fournisseur a la creation,
--                   modifiable tant que rien n'est recu
--   commande_achat.taux_tva : fige a la creation (comme vente et avoir) ; changer le
--                   parametre global ne modifie pas les dettes en cours
--   commande_achat.montant_paye : cumul des paiements fournisseur non annules
--   statut_reglement : valeur SYSTEME calculee (jamais stockee), libelles et couleurs
--   paiement_fournisseur : sorties d'argent vers le fournisseur, plusieurs par commande,
--                   acompte possible avant reception. Une erreur se corrige par
--                   annulation tracee avec motif, jamais par suppression.
--
-- Du       = somme (quantite recue x prix unitaire) des receptions validees, TTC au taux fige.
-- Reste    = du - paye, si positif ; avance = paye - du, si positif.
-- Echeance = date de la reception + delai ; paiements imputes a la plus ancienne reception.
-- =====================================================================

ALTER TABLE fournisseur ADD COLUMN delai_paiement_jours INTEGER NOT NULL DEFAULT 0
    CHECK (delai_paiement_jours BETWEEN 0 AND 365);
-- NULL = pas de plafond
ALTER TABLE fournisseur ADD COLUMN plafond_credit NUMERIC(18, 2) CHECK (plafond_credit >= 0);

ALTER TABLE commande_achat ADD COLUMN delai_paiement_jours INTEGER NOT NULL DEFAULT 0
    CHECK (delai_paiement_jours BETWEEN 0 AND 365);
ALTER TABLE commande_achat ADD COLUMN taux_tva NUMERIC(5, 2) NOT NULL DEFAULT 0
    CHECK (taux_tva >= 0 AND taux_tva <= 100);
ALTER TABLE commande_achat ADD COLUMN montant_paye NUMERIC(18, 2) NOT NULL DEFAULT 0
    CHECK (montant_paye >= 0);

-- Commandes existantes : le taux actuel, celui qu'affiche deja la fiche
UPDATE commande_achat SET taux_tva = COALESCE((SELECT p.taux_tva FROM parametre p ORDER BY p.id LIMIT 1), 0);

CREATE TABLE statut_reglement (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO statut_reglement (id, code, libelle, couleur) VALUES
    (1, 'RIEN_A_PAYER', 'Rien à payer',         'secondary'),
    (2, 'NON_REGLEE',   'Non réglée',           'primary'),
    (3, 'PARTIELLE',    'Partiellement réglée', 'warning'),
    (4, 'REGLEE',       'Réglée',               'success'),
    (5, 'EN_RETARD',    'En retard',            'danger'),
    (6, 'AVANCE',       'Avance versée',        'info');

CREATE TABLE paiement_fournisseur (
    id               BIGSERIAL      PRIMARY KEY,
    commande_id      BIGINT         NOT NULL REFERENCES commande_achat (id),
    date_paiement    DATE           NOT NULL,
    montant          NUMERIC(18, 2) NOT NULL CHECK (montant > 0),
    mode_paiement_id SMALLINT       NOT NULL REFERENCES mode_paiement (id),
    -- n° de transaction mobile money, de cheque, de virement ou facture du fournisseur
    reference        VARCHAR(100),
    saisi_par_id     BIGINT         NOT NULL REFERENCES utilisateur (id),
    date_saisie      TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    annule           BOOLEAN        NOT NULL DEFAULT FALSE,
    motif_annulation VARCHAR(255),
    annule_par_id    BIGINT         REFERENCES utilisateur (id),
    date_annulation  TIMESTAMP,
    CONSTRAINT ck_paiement_fournisseur_annulation
        CHECK (NOT annule OR (motif_annulation IS NOT NULL AND annule_par_id IS NOT NULL))
);

CREATE INDEX idx_paiement_fournisseur_commande ON paiement_fournisseur (commande_id);
CREATE INDEX idx_paiement_fournisseur_mode     ON paiement_fournisseur (mode_paiement_id);
CREATE INDEX idx_paiement_fournisseur_date     ON paiement_fournisseur (date_paiement);
