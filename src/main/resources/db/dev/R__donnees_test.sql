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

-- =====================================================================
-- Module Achats : fournisseurs locaux, articles, bons de commande
-- =====================================================================

INSERT INTO fournisseur (nom, contact, telephone, email, adresse, nif, stat, actif) VALUES
    ('Quincaillerie Andravoahangy', 'Rakoto Jean',   '034 11 222 33', 'contact@quinc-andra.test', 'Andravoahangy, Antananarivo', '3000123456', '46101 11 2010 0 01234', TRUE),
    ('Fer et Acier Tana',          'Rasoa Hanta',   '032 44 555 66', 'ventes@feracier.test',     'Zone Forello, Tanjombato',   '3000654321', NULL,                    TRUE),
    ('Scierie Ambohimanarina',     'Randria Paul',  '033 77 888 99', NULL,                       'Ambohimanarina, Antananarivo', NULL,       NULL,                    TRUE),
    ('Ancien Fournisseur',         NULL,            NULL,            NULL,                       NULL,                          NULL,       NULL,                    FALSE)
ON CONFLICT ((LOWER(nom))) DO NOTHING;

-- Articles : la beche (produit fini) est fabriquee avec 2 kg de lame ressort et un manche ;
-- les clous et les rivets s'achetent obligatoirement par paquet mais se gerent a la piece.
INSERT INTO article (reference, designation, type_article_id, unite_id, unite_achat_id, quantite_par_unite_achat, description) VALUES
    ('ART-0001', 'Lame ressort',         pg_temp.ref('type_article', 'MATIERE_PREMIERE'), pg_temp.ref('unite', 'KG'),    NULL, NULL, 'Acier de récupération pour les outils forgés'),
    ('ART-0002', 'Manche en bois',       pg_temp.ref('type_article', 'MATIERE_PREMIERE'), pg_temp.ref('unite', 'PIECE'), NULL, NULL, 'Manche en eucalyptus, 1,10 m'),
    ('ART-0003', 'Bêche',                pg_temp.ref('type_article', 'PRODUIT_FINI'),     pg_temp.ref('unite', 'PIECE'), NULL, NULL, 'Bêche forgée avec manche'),
    ('ART-0004', 'Clous 8 cm',           pg_temp.ref('type_article', 'NEGOCE'),           pg_temp.ref('unite', 'PIECE'), pg_temp.ref('unite', 'PAQUET'), 100, 'Achetés par paquet de 100, vendus à la pièce'),
    ('ART-0005', 'Fil de fer recuit',    pg_temp.ref('type_article', 'MATIERE_PREMIERE'), pg_temp.ref('unite', 'KG'),    NULL, NULL, NULL),
    ('ART-0006', 'Rivets acier',         pg_temp.ref('type_article', 'MATIERE_PREMIERE'), pg_temp.ref('unite', 'PIECE'), pg_temp.ref('unite', 'PAQUET'), 50,  'Fixation lame / manche, paquet de 50'),
    ('ART-0007', 'Ancienne pioche',      pg_temp.ref('type_article', 'NEGOCE'),           pg_temp.ref('unite', 'PIECE'), NULL, NULL, 'Article désactivé')
ON CONFLICT (reference) DO NOTHING;
UPDATE article SET actif = FALSE WHERE reference = 'ART-0007';

-- Le compteur ART repart apres la plus grande reference existante
INSERT INTO numerotation (prefixe, annee, dernier)
SELECT 'ART', 0, COALESCE(MAX(CAST(SUBSTRING(reference FROM '^ART-([0-9]{1,9})$') AS INTEGER)), 0) FROM article
ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = GREATEST(numerotation.dernier, EXCLUDED.dernier);

INSERT INTO commande_achat (numero, fournisseur_id, date_commande, date_livraison_prevue, statut_id, observations, cree_par_id)
SELECT c.numero, f.id, c.date_commande, c.livraison, pg_temp.ref('statut_commande', c.statut), c.obs, u.id
FROM (VALUES
        ('CA-2026-0001', 'Quincaillerie Andravoahangy', DATE '2026-12-12', DATE '2026-12-19', 'BROUILLON', 'Devis du 11/12 à confirmer'),
        ('CA-2026-0002', 'Fer et Acier Tana',           DATE '2026-12-01', DATE '2026-12-10', 'COMMANDEE', 'Livraison à l''atelier'),
        ('CA-2026-0003', 'Scierie Ambohimanarina',      DATE '2026-12-08', DATE '2026-12-22', 'COMMANDEE', NULL),
        ('CA-2026-0004', 'Quincaillerie Andravoahangy', DATE '2026-11-20', DATE '2026-11-27', 'ANNULEE',   'Remplacée par CA-2026-0001')
     ) AS c (numero, fournisseur, date_commande, livraison, statut, obs)
JOIN fournisseur f ON f.nom = c.fournisseur
JOIN utilisateur u ON u.username = 'acheteur'
ON CONFLICT (numero) DO NOTHING;

-- Lignes : quantite et prix dans l'unite de commande (paquet pour les articles conditionnes)
INSERT INTO ligne_commande_achat (commande_id, article_id, unite_commande_id, quantite_par_unite, quantite_commandee, prix_unitaire)
SELECT c.id, a.id, COALESCE(a.unite_achat_id, a.unite_id), COALESCE(a.quantite_par_unite_achat, 1), l.quantite, l.prix
FROM (VALUES
        ('CA-2026-0001', 'ART-0004',   5,  12000),
        ('CA-2026-0001', 'ART-0005',  10,   9500),
        ('CA-2026-0001', 'ART-0006',   4,   7500),
        ('CA-2026-0002', 'ART-0001', 200,   4500),
        ('CA-2026-0003', 'ART-0002', 100,   3000),
        ('CA-2026-0004', 'ART-0004',   3,  12500)
     ) AS l (numero, reference, quantite, prix)
JOIN commande_achat c ON c.numero = l.numero
JOIN article a        ON a.reference = l.reference
ON CONFLICT (commande_id, article_id) DO NOTHING;

UPDATE commande_achat c
SET montant_total = t.total
FROM (SELECT commande_id, SUM(quantite_commandee * prix_unitaire) AS total
      FROM ligne_commande_achat GROUP BY commande_id) t
WHERE t.commande_id = c.id AND c.numero LIKE 'CA-2026-000_';

INSERT INTO numerotation (prefixe, annee, dernier) VALUES ('CA', 2026, 4)
ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = GREATEST(numerotation.dernier, EXCLUDED.dernier);
