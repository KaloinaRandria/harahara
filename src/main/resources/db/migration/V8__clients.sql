-- =====================================================================
-- V8 : clients
--   type_client    : valeur SYSTEME (particulier, professionnel)
--   client         : NIF et STAT obligatoires pour un professionnel (mentions de facture) ;
--                    plafond_credit = montant TTC maximal du (0 = comptant), utilise
--                    avec les paiements ; comptoir = client generique des ventes anonymes
--                    (un seul, jamais desactive).
-- =====================================================================

CREATE TABLE type_client (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO type_client (id, code, libelle, couleur) VALUES
    (1, 'PARTICULIER',   'Particulier',   'secondary'),
    (2, 'PROFESSIONNEL', 'Professionnel', 'primary');

CREATE TABLE client (
    id             BIGSERIAL      PRIMARY KEY,
    nom            VARCHAR(150)   NOT NULL,
    type_client_id SMALLINT       NOT NULL REFERENCES type_client (id),
    telephone      VARCHAR(50),
    email          VARCHAR(150),
    adresse        VARCHAR(255),
    nif            VARCHAR(50),
    stat           VARCHAR(50),
    plafond_credit NUMERIC(18, 2) NOT NULL DEFAULT 0 CHECK (plafond_credit >= 0),
    observations   TEXT,
    comptoir       BOOLEAN        NOT NULL DEFAULT FALSE,
    actif          BOOLEAN        NOT NULL DEFAULT TRUE,
    date_creation  TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- type_client 2 = PROFESSIONNEL
    CONSTRAINT ck_client_pro CHECK (type_client_id <> 2 OR (nif IS NOT NULL AND stat IS NOT NULL)),
    CONSTRAINT ck_client_comptoir CHECK (NOT comptoir OR (actif AND type_client_id = 1))
);

-- Un NIF n'appartient qu'a un seul client ; un seul client comptoir
CREATE UNIQUE INDEX ux_client_nif ON client (LOWER(nif)) WHERE nif IS NOT NULL;
CREATE UNIQUE INDEX ux_client_comptoir ON client (comptoir) WHERE comptoir;
CREATE INDEX idx_client_nom ON client (LOWER(nom));

INSERT INTO client (nom, type_client_id, comptoir, observations)
VALUES ('Client comptoir', 1, TRUE, 'Client générique des ventes au comptoir sans nom.');
