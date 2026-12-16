-- =====================================================================
-- V13 : remboursement du trop-percu (module 4, paiements et avoirs)
--   remboursement : argent rendu au client quand une facture deja payee est creditee par
--                   un avoir. Jamais plus que le trop-percu. Ne touche ni au stock ni a la
--                   marge (l'avoir les a deja corriges). Une erreur se corrige par
--                   annulation tracee avec motif, jamais par suppression.
--
-- Encaisse net  = paiements non annules - remboursements non annules.
-- Reste a payer = total TTC - avoirs TTC - encaisse net (trop-percu si negatif).
-- =====================================================================

-- Cumul sur la facture (mis a jour par l'application, facture verrouillee)
ALTER TABLE vente ADD COLUMN montant_rembourse NUMERIC(18, 2) NOT NULL DEFAULT 0 CHECK (montant_rembourse >= 0);

CREATE TABLE remboursement (
    id                 BIGSERIAL      PRIMARY KEY,
    vente_id           BIGINT         NOT NULL REFERENCES vente (id),
    date_remboursement DATE           NOT NULL,
    montant            NUMERIC(18, 2) NOT NULL CHECK (montant > 0),
    mode_paiement_id   SMALLINT       NOT NULL REFERENCES mode_paiement (id),
    -- n° de transaction mobile money, de cheque ou de virement
    reference          VARCHAR(100),
    saisi_par_id       BIGINT         NOT NULL REFERENCES utilisateur (id),
    date_saisie        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    annule             BOOLEAN        NOT NULL DEFAULT FALSE,
    motif_annulation   VARCHAR(255),
    annule_par_id      BIGINT         REFERENCES utilisateur (id),
    date_annulation    TIMESTAMP,
    CONSTRAINT ck_remboursement_annulation CHECK (NOT annule OR (motif_annulation IS NOT NULL AND annule_par_id IS NOT NULL))
);

CREATE INDEX idx_remboursement_vente ON remboursement (vente_id);
CREATE INDEX idx_remboursement_mode  ON remboursement (mode_paiement_id);
