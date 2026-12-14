-- =====================================================================
-- Donnees de test : DEV / UAT UNIQUEMENT (dossier db/dev, charge par les
-- profils dev et uat, jamais en production). Script "repeatable" (R__) :
-- Flyway le rejoue automatiquement a chaque modification de ce fichier.
--
-- Mot de passe de TOUS les comptes de test : Harahara@2026
-- (hash BCrypt ci-dessous)
-- =====================================================================

-- Identifiant d'une valeur de referentiel a partir de son code (les tables stockent des SMALLINT)
CREATE OR REPLACE FUNCTION pg_temp.ref(p_table TEXT, p_code TEXT) RETURNS SMALLINT AS $f$
DECLARE
    v_id SMALLINT;
BEGIN
    IF p_code IS NULL THEN
        RETURN NULL;
    END IF;
    EXECUTE format('SELECT id FROM %I WHERE code = $1', p_table) INTO v_id USING p_code;
    IF v_id IS NULL THEN
        RAISE EXCEPTION 'Code % inconnu dans la table %', p_code, p_table;
    END IF;
    RETURN v_id;
END
$f$ LANGUAGE plpgsql;

INSERT INTO utilisateur (username, password, nom_complet, email, actif) VALUES
    ('admin',     '{bcrypt}$2a$10$UzAVSikEKKgadO2LNW.j5.cA8TvkZfvWbBWEXuYHzQJrHAvv462ZS', 'Administrateur Test',   'admin@harahara.test',    TRUE),
    ('stock',     '{bcrypt}$2a$10$UzAVSikEKKgadO2LNW.j5.cA8TvkZfvWbBWEXuYHzQJrHAvv462ZS', 'Gestionnaire Stock',    'stock@harahara.test',    TRUE),
    ('vendeur',   '{bcrypt}$2a$10$UzAVSikEKKgadO2LNW.j5.cA8TvkZfvWbBWEXuYHzQJrHAvv462ZS', 'Vendeur Test',          'vendeur@harahara.test',  TRUE),
    ('acheteur',  '{bcrypt}$2a$10$UzAVSikEKKgadO2LNW.j5.cA8TvkZfvWbBWEXuYHzQJrHAvv462ZS', 'Acheteur Test',         'acheteur@harahara.test', TRUE),
    -- plusieurs roles sur un meme compte
    ('polyvalent','{bcrypt}$2a$10$UzAVSikEKKgadO2LNW.j5.cA8TvkZfvWbBWEXuYHzQJrHAvv462ZS', 'Vendeur et Magasinier', 'poly@harahara.test',     TRUE),
    -- double controle : l'un cree, l'autre valide
    ('maker',     '{bcrypt}$2a$10$UzAVSikEKKgadO2LNW.j5.cA8TvkZfvWbBWEXuYHzQJrHAvv462ZS', 'Initiateur Test',       'maker@harahara.test',    TRUE),
    ('checker',   '{bcrypt}$2a$10$UzAVSikEKKgadO2LNW.j5.cA8TvkZfvWbBWEXuYHzQJrHAvv462ZS', 'Validateur Test',       'checker@harahara.test',  TRUE),
    -- compte desactive : la connexion doit etre refusee
    ('inactif',   '{bcrypt}$2a$10$UzAVSikEKKgadO2LNW.j5.cA8TvkZfvWbBWEXuYHzQJrHAvv462ZS', 'Compte Desactive',      'inactif@harahara.test',  FALSE)
ON CONFLICT (username) DO NOTHING;

INSERT INTO utilisateur_role (utilisateur_id, role_id)
SELECT u.id, r.id
FROM (VALUES
        ('admin',      'ADMIN'),
        ('stock',      'GESTIONNAIRE_STOCK'),
        ('vendeur',    'VENDEUR'),
        ('acheteur',   'ACHETEUR'),
        ('polyvalent', 'VENDEUR'),
        ('polyvalent', 'GESTIONNAIRE_STOCK'),
        ('maker',      'VENDEUR'),
        ('maker',      'ACHETEUR'),
        ('maker',      'MAKER'),
        ('checker',    'VENDEUR'),
        ('checker',    'ACHETEUR'),
        ('checker',    'CHECKER'),
        ('inactif',    'VENDEUR')
     ) AS a (username, code)
JOIN utilisateur u ON u.username = a.username
JOIN role r        ON r.code     = a.code
ON CONFLICT DO NOTHING;
