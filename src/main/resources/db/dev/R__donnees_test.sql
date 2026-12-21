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

-- Entrepot propose par defaut : tous les documents de ce script y sont rattaches
CREATE OR REPLACE FUNCTION pg_temp.entrepot_principal() RETURNS BIGINT AS $f$
    SELECT id FROM entrepot WHERE principal;
$f$ LANGUAGE sql;

-- Part d'un entrepot dans le stock d'un article (creee au besoin) ; retourne la quantite obtenue
CREATE OR REPLACE FUNCTION pg_temp.varier_entrepot(p_article BIGINT, p_entrepot BIGINT, p_variation NUMERIC,
                                                   p_quand TIMESTAMP) RETURNS NUMERIC AS $f$
DECLARE
    v_quantite NUMERIC;
BEGIN
    INSERT INTO stock_entrepot (article_id, entrepot_id, quantite, date_maj) VALUES (p_article, p_entrepot, 0, p_quand)
    ON CONFLICT (article_id, entrepot_id) DO NOTHING;
    UPDATE stock_entrepot SET quantite = quantite + p_variation, date_maj = p_quand
    WHERE article_id = p_article AND entrepot_id = p_entrepot
    RETURNING quantite INTO v_quantite;
    RETURN v_quantite;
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
        ('maker',      'GESTIONNAIRE_STOCK'),
        ('maker',      'MAKER'),
        ('checker',    'VENDEUR'),
        ('checker',    'ACHETEUR'),
        ('checker',    'GESTIONNAIRE_STOCK'),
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
    ('ART-0007', 'Ancienne pioche',      pg_temp.ref('type_article', 'NEGOCE'),           pg_temp.ref('unite', 'PIECE'), NULL, NULL, 'Article désactivé'),
    ('ART-0008', 'Râteau',               pg_temp.ref('type_article', 'PRODUIT_FINI'),     pg_temp.ref('unite', 'PIECE'), NULL, NULL, 'Râteau forgé 12 dents')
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

-- =====================================================================
-- Module Ventes : stock initial, prix de vente, clients, ventes
-- =====================================================================

-- Stock initial (en unites de stock) au cout unitaire du moment, produits finis compris.
-- Rejoue sans doublon.
INSERT INTO stock (article_id, quantite, cmup)
SELECT a.id, s.quantite, s.cout
FROM (VALUES
        ('ART-0001', 500,  4500),
        ('ART-0002', 120,  3000),
        ('ART-0003',  40, 18000),
        ('ART-0004', 1250,  120),
        ('ART-0005',  80,  9500),
        ('ART-0006', 600,   150),
        ('ART-0008',  15, 14000)
     ) AS s (reference, quantite, cout)
JOIN article a ON a.reference = s.reference
ON CONFLICT (article_id) DO NOTHING;

-- tout le stock initial est dans l'entrepot principal
INSERT INTO stock_entrepot (article_id, entrepot_id, quantite)
SELECT s.article_id, pg_temp.entrepot_principal(), s.quantite FROM stock s
WHERE NOT EXISTS (SELECT 1 FROM stock_entrepot x WHERE x.article_id = s.article_id);

INSERT INTO mouvement_stock (article_id, entrepot_id, type_mouvement_id, quantite, cout_unitaire, quantite_apres,
                             quantite_apres_entrepot, cmup_apres, reference, utilisateur_id)
SELECT s.article_id, pg_temp.entrepot_principal(), pg_temp.ref('type_mouvement', 'STOCK_INITIAL'), s.quantite, s.cmup, s.quantite,
       s.quantite, s.cmup, 'STOCK-INITIAL', u.id
FROM stock s
JOIN utilisateur u ON u.username = 'admin'
WHERE s.quantite > 0
  AND NOT EXISTS (SELECT 1 FROM mouvement_stock m WHERE m.article_id = s.article_id);

-- Prix de vente HT : produits finis et negoce seulement. Les clous se vendent a la piece
-- (150) ou au paquet de 100 a un prix de gros (13 500 au lieu de 15 000).
UPDATE article a SET prix_vente_ht = p.prix, prix_vente_conditionnement_ht = p.prix_paquet
FROM (VALUES
        ('ART-0003', 25000, NULL),
        ('ART-0004',   150, 13500),
        ('ART-0007',  9000, NULL),
        ('ART-0008', 21000, NULL)
     ) AS p (reference, prix, prix_paquet)
WHERE a.reference = p.reference AND a.prix_vente_ht IS NULL;

INSERT INTO client (nom, type_client_id, telephone, email, adresse, nif, stat, plafond_credit, actif)
SELECT c.nom, pg_temp.ref('type_client', c.type), c.tel, c.email, c.adresse, c.nif, c.stat, c.plafond, c.actif
FROM (VALUES
        ('Quincaillerie Analakely',    'PROFESSIONNEL', '034 20 111 22', 'achat@quinc-analakely.test', 'Analakely, Antananarivo', '4000111222', '46102 11 2015 0 05678', 2000000, TRUE),
        ('Coopérative agricole Itasy', 'PROFESSIONNEL', '033 15 333 44', NULL,                         'Miarinarivo, Itasy',      '4000333444', '01111 11 2019 0 00042',  500000, TRUE),
        ('Rabe Hery',                  'PARTICULIER',   '032 05 555 66', NULL,                         'Ambohijatovo',            NULL,         NULL,                          0, TRUE),
        ('Ancien Client',              'PARTICULIER',   NULL,            NULL,                         NULL,                      NULL,         NULL,                          0, FALSE)
     ) AS c (nom, type, tel, email, adresse, nif, stat, plafond, actif)
WHERE NOT EXISTS (SELECT 1 FROM client x WHERE LOWER(x.nom) = LOWER(c.nom));

-- Ventes : DEV-1 brouillon, DEV-2 a valider (se testent dans l'application) ; DEV-3 a DEV-6
-- sont inserees en brouillon puis facturees plus bas (sortie de stock, numero FV).
-- Repere de rejeu : l'observation commence par « DEV- ».
INSERT INTO vente (client_id, entrepot_id, date_vente, statut_id, taux_tva, observations, motif_controle, vendeur_id)
SELECT c.id, pg_temp.entrepot_principal(), CURRENT_DATE, pg_temp.ref('statut_vente', v.statut), (SELECT taux_tva FROM parametre WHERE id = 1),
       v.obs, v.motif, u.id
FROM (VALUES
        ('Rabe Hery',               'BROUILLON', 'vendeur', 'DEV-1 Bêches et clous à la pièce', NULL),
        ('Quincaillerie Analakely', 'A_VALIDER', 'maker',   'DEV-2 Clous au paquet et à la pièce, prix négocié',
         'ART-0004 (paquet) : remise de 18,52 % (plafond vendeur 10 %)'),
        ('Coopérative agricole Itasy', 'BROUILLON', 'vendeur', 'DEV-3 Facture à crédit : bêches, clous au paquet et à la pièce', NULL),
        ('Rabe Hery',                  'BROUILLON', 'vendeur', 'DEV-4 Facture payée comptant', NULL),
        ('Rabe Hery',                  'BROUILLON', 'vendeur', 'DEV-5 Trop-perçu à rembourser', NULL),
        ('Quincaillerie Analakely',    'BROUILLON', 'vendeur', 'DEV-6 Trop-perçu déjà remboursé', NULL)
     ) AS v (client, statut, vendeur, obs, motif)
JOIN client c      ON c.nom = v.client
JOIN utilisateur u ON u.username = v.vendeur
WHERE NOT EXISTS (SELECT 1 FROM vente x WHERE x.observations = v.obs);

-- Lignes : unite vendue et contenance figees ; prix dans l'unite vendue
INSERT INTO ligne_vente (vente_id, article_id, unite_vente_id, quantite_par_unite, quantite,
                         prix_catalogue_ht, remise_pct, prix_unitaire_ht, montant_ht)
SELECT v.id, a.id,
       CASE WHEN l.paquet THEN a.unite_achat_id ELSE a.unite_id END,
       CASE WHEN l.paquet THEN a.quantite_par_unite_achat ELSE 1 END,
       l.quantite, l.catalogue, l.remise, l.net, l.quantite * l.net
FROM (VALUES
        ('DEV-1 Bêches et clous à la pièce',                   'ART-0003', FALSE,  2, 25000,  0.00, 25000),
        ('DEV-1 Bêches et clous à la pièce',                   'ART-0004', FALSE, 30,   150,  0.00,   150),
        ('DEV-2 Clous au paquet et à la pièce, prix négocié', 'ART-0004', TRUE,   3, 13500, 18.52, 11000),
        ('DEV-2 Clous au paquet et à la pièce, prix négocié', 'ART-0004', FALSE, 50,   150,  0.00,   150),
        ('DEV-3 Facture à crédit : bêches, clous au paquet et à la pièce', 'ART-0003', FALSE,  5, 25000, 0.00, 25000),
        ('DEV-3 Facture à crédit : bêches, clous au paquet et à la pièce', 'ART-0004', TRUE,   2, 13500, 0.00, 13500),
        ('DEV-3 Facture à crédit : bêches, clous au paquet et à la pièce', 'ART-0004', FALSE, 40,   150, 0.00,   150),
        ('DEV-4 Facture payée comptant',                                  'ART-0008', FALSE,  1, 21000, 0.00, 21000),
        ('DEV-5 Trop-perçu à rembourser',                                 'ART-0003', FALSE,  4, 25000, 0.00, 25000),
        ('DEV-6 Trop-perçu déjà remboursé',                               'ART-0003', FALSE,  2, 25000, 0.00, 25000)
     ) AS l (obs, reference, paquet, quantite, catalogue, remise, net)
JOIN vente v   ON v.observations = l.obs AND v.numero IS NULL
JOIN article a ON a.reference = l.reference
ON CONFLICT (vente_id, article_id, unite_vente_id) DO NOTHING;

UPDATE vente v
SET total_brut_ht = t.brut, total_ht = t.ht, total_remise = t.brut - t.ht,
    total_tva = ROUND(t.ht * v.taux_tva / 100), total_ttc = t.ht + ROUND(t.ht * v.taux_tva / 100)
FROM (SELECT vente_id, ROUND(SUM(quantite * prix_catalogue_ht)) AS brut, ROUND(SUM(montant_ht)) AS ht
      FROM ligne_vente GROUP BY vente_id) t
WHERE t.vente_id = v.id AND v.numero IS NULL AND v.observations LIKE 'DEV-%';

-- Facturation de DEV-3 a DEV-6 (comme VenteService.finaliser) : numero FV, sortie de stock
-- en unites de stock au CMUP, cout fige sur la ligne, marge. Seulement si encore brouillon et si
-- le stock suffit (base de dev deja utilisee) : sinon la vente reste un brouillon.
DO $dev$
DECLARE
    v RECORD;
    l RECORD;
    v_stock RECORD;
    v_numero TEXT;
    v_qte NUMERIC;
BEGIN
    FOR v IN SELECT * FROM vente
             WHERE observations IN ('DEV-3 Facture à crédit : bêches, clous au paquet et à la pièce',
                                    'DEV-4 Facture payée comptant',
                                    'DEV-5 Trop-perçu à rembourser',
                                    'DEV-6 Trop-perçu déjà remboursé')
               AND statut_id = pg_temp.ref('statut_vente', 'BROUILLON')
             ORDER BY id
    LOOP
        IF EXISTS (SELECT 1 FROM ligne_vente lv
                   LEFT JOIN stock_entrepot s ON s.article_id = lv.article_id AND s.entrepot_id = v.entrepot_id
                   WHERE lv.vente_id = v.id
                   GROUP BY lv.article_id, s.quantite
                   HAVING SUM(lv.quantite * lv.quantite_par_unite) > COALESCE(s.quantite, 0)) THEN
            CONTINUE;
        END IF;

        INSERT INTO numerotation (prefixe, annee, dernier)
        VALUES ('FV', EXTRACT(YEAR FROM CURRENT_DATE)::INT, 1)
        ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = numerotation.dernier + 1
        RETURNING 'FV-' || annee || '-' || LPAD(dernier::TEXT, 4, '0') INTO v_numero;

        FOR l IN SELECT * FROM ligne_vente WHERE vente_id = v.id ORDER BY article_id, quantite_par_unite LOOP
            v_qte := l.quantite * l.quantite_par_unite;
            UPDATE stock SET quantite = quantite - v_qte, date_maj = CURRENT_TIMESTAMP
            WHERE article_id = l.article_id
            RETURNING quantite, cmup INTO v_stock;
            UPDATE ligne_vente SET cout_unitaire = v_stock.cmup WHERE id = l.id;
            INSERT INTO mouvement_stock (article_id, entrepot_id, quantite_apres_entrepot, type_mouvement_id, quantite,
                                         cout_unitaire, quantite_apres, cmup_apres, reference, vente_id, utilisateur_id)
            VALUES (l.article_id, v.entrepot_id,
                    pg_temp.varier_entrepot(l.article_id, v.entrepot_id, -v_qte, CURRENT_TIMESTAMP::TIMESTAMP), pg_temp.ref('type_mouvement', 'SORTIE_VENTE'), v_qte, v_stock.cmup,
                    v_stock.quantite, v_stock.cmup, v_numero, v.id, v.vendeur_id);
        END LOOP;

        UPDATE vente x
        SET numero = v_numero, statut_id = pg_temp.ref('statut_vente', 'VALIDEE'), date_validation = CURRENT_TIMESTAMP,
            cout_total = c.cout, marge_totale = x.total_ht - c.cout
        FROM (SELECT ROUND(SUM(cout_unitaire * quantite * quantite_par_unite)) AS cout
              FROM ligne_vente WHERE vente_id = v.id) c
        WHERE x.id = v.id;
    END LOOP;
END
$dev$;

-- Paiements : DEV-3 payee en partie (MVola, a credit pour le reste), DEV-4 et DEV-5 soldees en
-- especes, DEV-6 soldee apres un premier paiement saisi par erreur puis annule par l'ADMIN
-- (montant NULL = total de la facture, qui depend du taux de TVA)
INSERT INTO paiement (vente_id, date_paiement, montant, mode_paiement_id, reference, saisi_par_id,
                      annule, motif_annulation, annule_par_id, date_annulation)
SELECT v.id, CURRENT_DATE, COALESCE(p.montant, v.total_ttc), pg_temp.ref('mode_paiement', p.mode), p.reference, u.id,
       p.motif IS NOT NULL, p.motif, a.id, CASE WHEN p.motif IS NOT NULL THEN CURRENT_TIMESTAMP END
FROM (VALUES
        (1, 'DEV-3 Facture à crédit : bêches, clous au paquet et à la pièce', 100000, 'MVOLA',   'MP-DEV-0001', NULL),
        (2, 'DEV-4 Facture payée comptant',                                   NULL, 'ESPECES', NULL,          NULL),
        (3, 'DEV-5 Trop-perçu à rembourser',                                  NULL, 'ESPECES', NULL,          NULL),
        (4, 'DEV-6 Trop-perçu déjà remboursé',                                5000, 'MVOLA',   'MP-DEV-0002', 'DEV Erreur de montant'),
        (5, 'DEV-6 Trop-perçu déjà remboursé',                                NULL, 'MVOLA',   'MP-DEV-0003', NULL)
     ) AS p (ordre, obs, montant, mode, reference, motif)
JOIN vente v       ON v.observations = p.obs AND v.statut_id = pg_temp.ref('statut_vente', 'VALIDEE')
JOIN utilisateur u ON u.username = 'vendeur'
LEFT JOIN utilisateur a ON a.username = 'admin' AND p.motif IS NOT NULL
WHERE NOT EXISTS (SELECT 1 FROM paiement x WHERE x.vente_id = v.id)
ORDER BY p.ordre;

UPDATE vente v SET montant_paye = p.total
FROM (SELECT vente_id, SUM(montant) AS total FROM paiement WHERE NOT annule GROUP BY vente_id) p
WHERE p.vente_id = v.id AND v.observations LIKE 'DEV-%';

-- Avoirs sur DEV-3, DEV-5 et DEV-6 (comme AvoirService.creer) : 1 beche rendue, retour en stock au
-- cout de la facture. DEV-5 et DEV-6 etant deja payees, l'avoir laisse un trop-percu.
DO $dev$
DECLARE
    d RECORD;
    v_vente RECORD;
    v_ligne RECORD;
    v_numero TEXT;
    v_avoir BIGINT;
    v_ht NUMERIC;
    v_tva NUMERIC;
    v_stock RECORD;
BEGIN
    FOR d IN SELECT * FROM (VALUES
                (1, 'DEV-3 Facture à crédit : bêches, clous au paquet et à la pièce', 'DEV Retour client : bêche au manche fêlé'),
                (2, 'DEV-5 Trop-perçu à rembourser', 'DEV Retour client : une bêche en trop'),
                (3, 'DEV-6 Trop-perçu déjà remboursé', 'DEV Retour client : bêche non conforme')
             ) AS x (ordre, obs, motif) ORDER BY ordre
    LOOP
        SELECT * INTO v_vente FROM vente
        WHERE observations = d.obs
          AND statut_id = pg_temp.ref('statut_vente', 'VALIDEE');
        IF v_vente.id IS NULL OR EXISTS (SELECT 1 FROM avoir WHERE vente_id = v_vente.id) THEN
            CONTINUE;
        END IF;
        SELECT lv.* INTO v_ligne FROM ligne_vente lv JOIN article a ON a.id = lv.article_id
        WHERE lv.vente_id = v_vente.id AND a.reference = 'ART-0003';

        INSERT INTO numerotation (prefixe, annee, dernier)
        VALUES ('AV', EXTRACT(YEAR FROM CURRENT_DATE)::INT, 1)
        ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = numerotation.dernier + 1
        RETURNING 'AV-' || annee || '-' || LPAD(dernier::TEXT, 4, '0') INTO v_numero;

        v_ht := v_ligne.prix_unitaire_ht;
        v_tva := ROUND(v_ht * v_vente.taux_tva / 100);
        INSERT INTO avoir (numero, vente_id, entrepot_id, date_avoir, motif, taux_tva, total_ht, total_tva, total_ttc, cout_total, saisi_par_id)
        SELECT v_numero, v_vente.id, v_vente.entrepot_id, CURRENT_DATE, d.motif, v_vente.taux_tva,
               v_ht, v_tva, v_ht + v_tva, ROUND(v_ligne.cout_unitaire), u.id
        FROM utilisateur u WHERE u.username = 'checker'
        RETURNING id INTO v_avoir;
        INSERT INTO ligne_avoir (avoir_id, ligne_vente_id, quantite, montant_ht, retour_stock)
        VALUES (v_avoir, v_ligne.id, 1, v_ht, TRUE);
        UPDATE ligne_vente SET quantite_avoir = quantite_avoir + 1 WHERE id = v_ligne.id;
        UPDATE vente SET montant_avoirs = montant_avoirs + v_ht + v_tva WHERE id = v_vente.id;

        UPDATE stock
        SET cmup = ROUND((quantite * cmup + v_ligne.cout_unitaire) / (quantite + 1), 4),
            quantite = quantite + 1, date_maj = CURRENT_TIMESTAMP
        WHERE article_id = v_ligne.article_id
        RETURNING quantite, cmup INTO v_stock;
        INSERT INTO mouvement_stock (article_id, entrepot_id, quantite_apres_entrepot, type_mouvement_id, quantite,
                                     cout_unitaire, quantite_apres, cmup_apres, reference, vente_id, avoir_id, utilisateur_id)
        SELECT v_ligne.article_id, v_vente.entrepot_id,
               pg_temp.varier_entrepot(v_ligne.article_id, v_vente.entrepot_id, 1, CURRENT_TIMESTAMP::TIMESTAMP), pg_temp.ref('type_mouvement', 'RETOUR_VENTE'), 1, v_ligne.cout_unitaire,
               v_stock.quantite, v_stock.cmup, v_numero, v_vente.id, v_avoir, u.id
        FROM utilisateur u WHERE u.username = 'checker';
    END LOOP;
END
$dev$;

-- Remboursement du trop-percu de DEV-6 par le checker (comme RemboursementService) ; DEV-5 reste a faire
INSERT INTO remboursement (vente_id, date_remboursement, montant, mode_paiement_id, reference, saisi_par_id)
SELECT v.id, CURRENT_DATE, v.montant_paye + v.montant_avoirs - v.total_ttc, pg_temp.ref('mode_paiement', 'MVOLA'),
       'RB-DEV-0001', u.id
FROM vente v
JOIN utilisateur u ON u.username = 'checker'
WHERE v.observations = 'DEV-6 Trop-perçu déjà remboursé'
  AND v.statut_id = pg_temp.ref('statut_vente', 'VALIDEE')
  AND v.montant_paye + v.montant_avoirs - v.total_ttc > 0
  AND NOT EXISTS (SELECT 1 FROM remboursement x WHERE x.vente_id = v.id);

UPDATE vente v SET montant_rembourse = r.total
FROM (SELECT vente_id, SUM(montant) AS total FROM remboursement WHERE NOT annule GROUP BY vente_id) r
WHERE r.vente_id = v.id AND v.observations LIKE 'DEV-%';

-- =====================================================================
-- Module Receptions : 3 commandes recues ou en cours de reception
--   DEV-R1 : validee en partie (4 paquets de clous sur 10, 1 refuse ; 6 paquets de rivets sur 6)
--   DEV-R2 : a valider, saisie par maker (se teste avec checker)
--   DEV-R3 : rejetee par checker, a corriger par maker
-- Les numeros CA et BR viennent du compteur (des commandes ont pu etre creees a la main) :
-- le repere de rejeu est l'observation de la commande. DEV-R1 entre en stock comme
-- ReceptionService.valider (paquets convertis en pieces, CMUP recalcule).
-- =====================================================================
DO $dev$
DECLARE
    d RECORD;
    l RECORD;
    v_stock RECORD;
    v_numero TEXT;
    v_commande BIGINT;
    v_reception BIGINT;
    v_qte NUMERIC;
    v_cout NUMERIC;
    v_maker BIGINT := (SELECT id FROM utilisateur WHERE username = 'maker');
    v_checker BIGINT := (SELECT id FROM utilisateur WHERE username = 'checker');
BEGIN
    FOR d IN SELECT * FROM (VALUES
            ('DEV-R1 Clous et rivets', 'Quincaillerie Andravoahangy', 'PARTIELLEMENT_RECUE', 'VALIDEE', 'BL 1187', NULL),
            ('DEV-R2 Fil de fer',      'Fer et Acier Tana',           'COMMANDEE',           'A_VALIDER', 'BL 0452', NULL),
            ('DEV-R3 Manches',         'Scierie Ambohimanarina',      'COMMANDEE',           'REJETEE', NULL,
             'Le bon de livraison indique 50 manches, pas 60')
         ) AS t (obs, fournisseur, statut_ca, statut_br, obs_br, motif)
    LOOP
        CONTINUE WHEN EXISTS (SELECT 1 FROM commande_achat WHERE observations = d.obs);

        INSERT INTO numerotation (prefixe, annee, dernier)
        VALUES ('CA', EXTRACT(YEAR FROM CURRENT_DATE - 10)::INT, 1)
        ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = numerotation.dernier + 1
        RETURNING 'CA-' || annee || '-' || LPAD(dernier::TEXT, 4, '0') INTO v_numero;
        INSERT INTO commande_achat (numero, fournisseur_id, date_commande, date_livraison_prevue, statut_id, observations, cree_par_id)
        SELECT v_numero, f.id, CURRENT_DATE - 10, CURRENT_DATE + 5, pg_temp.ref('statut_commande', d.statut_ca), d.obs, v_maker
        FROM fournisseur f WHERE f.nom = d.fournisseur
        RETURNING id INTO v_commande;

        INSERT INTO numerotation (prefixe, annee, dernier)
        VALUES ('BR', EXTRACT(YEAR FROM CURRENT_DATE - 1)::INT, 1)
        ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = numerotation.dernier + 1
        RETURNING 'BR-' || annee || '-' || LPAD(dernier::TEXT, 4, '0') INTO v_numero;
        INSERT INTO reception (numero, commande_id, entrepot_id, date_reception, statut_id, observations, motif_rejet,
                               saisi_par_id, valide_par_id, date_validation)
        VALUES (v_numero, v_commande, pg_temp.entrepot_principal(), CURRENT_DATE - 1, pg_temp.ref('statut_reception', d.statut_br), d.obs_br, d.motif, v_maker,
                CASE WHEN d.statut_br <> 'A_VALIDER' THEN v_checker END,
                CASE WHEN d.statut_br <> 'A_VALIDER' THEN CURRENT_TIMESTAMP END)
        RETURNING id INTO v_reception;

        -- quantites et prix dans l'unite de commande (paquet pour les clous et les rivets)
        FOR l IN SELECT a.id AS article_id, COALESCE(a.unite_achat_id, a.unite_id) AS unite_id,
                        COALESCE(a.quantite_par_unite_achat, 1) AS contenance, x.*
                 FROM (VALUES
                         ('DEV-R1 Clous et rivets', 'ART-0004', 10, 13000, 4, 1, '1 paquet déchiré'),
                         ('DEV-R1 Clous et rivets', 'ART-0006',  6,  8000, 6, 0, NULL),
                         ('DEV-R2 Fil de fer',      'ART-0005', 40,  9800, 25.5, 0, 'Le reste la semaine prochaine'),
                         ('DEV-R3 Manches',         'ART-0002', 60,  3100, 60, 0, NULL)
                      ) AS x (obs, reference, commande, prix, recue, refusee, commentaire)
                 JOIN article a ON a.reference = x.reference
                 WHERE x.obs = d.obs ORDER BY x.reference
        LOOP
            WITH lc AS (
                INSERT INTO ligne_commande_achat (commande_id, article_id, unite_commande_id, quantite_par_unite,
                                                  quantite_commandee, prix_unitaire, quantite_recue)
                VALUES (v_commande, l.article_id, l.unite_id, l.contenance, l.commande, l.prix,
                        CASE WHEN d.statut_br = 'VALIDEE' THEN l.recue ELSE 0 END)
                RETURNING id)
            INSERT INTO ligne_reception (reception_id, ligne_commande_id, quantite_recue, quantite_refusee, commentaire)
            SELECT v_reception, lc.id, l.recue, l.refusee, l.commentaire FROM lc;

            IF d.statut_br = 'VALIDEE' THEN
                v_qte := l.recue * l.contenance;
                v_cout := ROUND(l.prix / l.contenance, 4);
                UPDATE stock
                SET cmup = ROUND((quantite * cmup + v_qte * v_cout) / (quantite + v_qte), 4),
                    quantite = quantite + v_qte, date_maj = CURRENT_TIMESTAMP
                WHERE article_id = l.article_id
                RETURNING quantite, cmup INTO v_stock;
                INSERT INTO mouvement_stock (article_id, entrepot_id, quantite_apres_entrepot, type_mouvement_id, quantite,
                                             cout_unitaire, quantite_apres, cmup_apres, reference, reception_id, utilisateur_id)
                VALUES (l.article_id, pg_temp.entrepot_principal(), pg_temp.varier_entrepot(l.article_id, pg_temp.entrepot_principal(), v_qte, CURRENT_TIMESTAMP::TIMESTAMP),
                        pg_temp.ref('type_mouvement', 'ENTREE_ACHAT'), v_qte, v_cout,
                        v_stock.quantite, v_stock.cmup, v_numero, v_reception, v_checker);
            END IF;
        END LOOP;

        UPDATE commande_achat SET montant_total = (SELECT SUM(quantite_commandee * prix_unitaire)
                                                   FROM ligne_commande_achat WHERE commande_id = v_commande)
        WHERE id = v_commande;
    END LOOP;
END
$dev$;

-- =====================================================================
-- Module Fabrication : ouvriers, nomenclatures et un ordre par statut utile
--   DEV-F1 : brouillon de maker (5 beches)
--   DEV-F2 : remise a valider (10 rateaux)
--   DEV-F3 : en cours (8 beches), matieres sorties
--   DEV-F4 : cloture a valider (6 rateaux dont 1 rate, 0,5 kg rendu)
--   DEV-F5 : termine (10 beches), 1 kg de lame consomme en trop
-- Saisis par maker, controles par checker. Les mouvements reproduisent
-- OrdreFabricationService (sortie au CMUP fige, retour, entree au cout de revient).
-- Repere de rejeu : l'observation de l'ordre.
-- =====================================================================
INSERT INTO ouvrier (nom, telephone, actif)
SELECT o.nom, o.tel, o.actif
FROM (VALUES
        ('Rakoto Jean', '034 11 222 33', TRUE),
        ('Randria Solo', '032 44 555 66', TRUE),
        ('Ancien Forgeron', NULL, FALSE)
     ) AS o (nom, tel, actif)
WHERE NOT EXISTS (SELECT 1 FROM ouvrier x WHERE LOWER(x.nom) = LOWER(o.nom));

INSERT INTO nomenclature (article_id, modifie_par_id)
SELECT a.id, u.id FROM article a JOIN utilisateur u ON u.username = 'stock'
WHERE a.reference IN ('ART-0003', 'ART-0008')
ON CONFLICT (article_id) DO NOTHING;

INSERT INTO ligne_nomenclature (nomenclature_id, article_id, quantite)
SELECT n.id, m.id, l.quantite
FROM (VALUES
        ('ART-0003', 'ART-0001', 2),   ('ART-0003', 'ART-0002', 1), ('ART-0003', 'ART-0006', 2),
        ('ART-0008', 'ART-0001', 1.5), ('ART-0008', 'ART-0002', 1), ('ART-0008', 'ART-0006', 2)
     ) AS l (produit, matiere, quantite)
JOIN article p      ON p.reference = l.produit
JOIN nomenclature n ON n.article_id = p.id
JOIN article m      ON m.reference = l.matiere
-- recette deja remplie (ou modifiee a la main) : on n'y touche pas
WHERE NOT EXISTS (SELECT 1 FROM ligne_nomenclature x WHERE x.nomenclature_id = n.id);

-- Mouvement de fabrication comme StockService ; retourne le cout du mouvement (CMUP pour une sortie)
CREATE OR REPLACE FUNCTION pg_temp.mouvement_of(p_article BIGINT, p_type TEXT, p_qte NUMERIC, p_cout NUMERIC,
                                                p_ordre BIGINT, p_numero TEXT, p_utilisateur BIGINT) RETURNS NUMERIC AS $f$
DECLARE
    v_cout NUMERIC := p_cout;
    v_stock RECORD;
BEGIN
    IF p_type = 'SORTIE_FABRICATION' THEN
        UPDATE stock SET quantite = quantite - p_qte, date_maj = CURRENT_TIMESTAMP
        WHERE article_id = p_article RETURNING quantite, cmup INTO v_stock;
        v_cout := v_stock.cmup;
    ELSE
        UPDATE stock
        SET cmup = ROUND((quantite * cmup + p_qte * v_cout) / (quantite + p_qte), 4),
            quantite = quantite + p_qte, date_maj = CURRENT_TIMESTAMP
        WHERE article_id = p_article RETURNING quantite, cmup INTO v_stock;
    END IF;
    INSERT INTO mouvement_stock (article_id, entrepot_id, quantite_apres_entrepot, type_mouvement_id, quantite,
                                 cout_unitaire, quantite_apres, cmup_apres, reference, ordre_fabrication_id, utilisateur_id)
    VALUES (p_article, pg_temp.entrepot_principal(),
            pg_temp.varier_entrepot(p_article, pg_temp.entrepot_principal(),
                                    CASE WHEN p_type = 'SORTIE_FABRICATION' THEN -p_qte ELSE p_qte END, CURRENT_TIMESTAMP::TIMESTAMP),
            pg_temp.ref('type_mouvement', p_type), p_qte, v_cout, v_stock.quantite, v_stock.cmup,
            p_numero, p_ordre, p_utilisateur);
    RETURN v_cout;
END
$f$ LANGUAGE plpgsql;

DO $dev$
DECLARE
    d RECORD;
    l RECORD;
    v_numero TEXT;
    v_ordre BIGINT;
    v_produit BIGINT;
    v_matieres NUMERIC;
    v_revient NUMERIC;
    v_maker BIGINT := (SELECT id FROM utilisateur WHERE username = 'maker');
    v_checker BIGINT := (SELECT id FROM utilisateur WHERE username = 'checker');
BEGIN
    -- lame : quantite remise si elle differe du besoin, puis quantite rendue
    FOR d IN SELECT * FROM (VALUES
            ('DEV-F1 Bêches, brouillon',          'ART-0003', 'Rakoto Jean',   5, 'BROUILLON',         NULL, 0,   NULL, NULL, NULL,  0),
            ('DEV-F2 Râteaux, remise à valider',  'ART-0008', 'Randria Solo', 10, 'REMISE_A_VALIDER',  NULL, 0,   NULL, NULL, NULL,  1),
            ('DEV-F3 Bêches en cours',            'ART-0003', 'Rakoto Jean',   8, 'EN_COURS',          17,   0,   NULL, NULL, NULL,  3),
            ('DEV-F4 Râteaux, retour à contrôler','ART-0008', 'Randria Solo',  6, 'CLOTURE_A_VALIDER', 9.5,  0.5, 5,    1,    9000,  5),
            ('DEV-F5 Bêches terminées',           'ART-0003', 'Rakoto Jean',  10, 'TERMINE',           22,   1,   10,   0,    20000, 8)
         ) AS t (obs, produit, ouvrier, quantite, statut, lame_remise, lame_rendue, bonne, ratee, main_oeuvre, jours)
    LOOP
        CONTINUE WHEN EXISTS (SELECT 1 FROM ordre_fabrication WHERE observations = d.obs);
        SELECT id INTO v_produit FROM article WHERE reference = d.produit;
        -- base deja utilisee a la main et stock trop bas : l'exemple est ignore plutot que de bloquer le demarrage
        CONTINUE WHEN EXISTS (
            SELECT 1 FROM ligne_nomenclature ln
            JOIN nomenclature n ON n.id = ln.nomenclature_id AND n.article_id = v_produit
            LEFT JOIN stock_entrepot s ON s.article_id = ln.article_id AND s.entrepot_id = pg_temp.entrepot_principal()
            WHERE COALESCE(s.quantite, 0) < ln.quantite * d.quantite + 5);

        INSERT INTO numerotation (prefixe, annee, dernier)
        VALUES ('OF', EXTRACT(YEAR FROM CURRENT_DATE - d.jours)::INT, 1)
        ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = numerotation.dernier + 1
        RETURNING 'OF-' || annee || '-' || LPAD(dernier::TEXT, 4, '0') INTO v_numero;

        INSERT INTO ordre_fabrication (numero, entrepot_id, entrepot_produit_id, article_id, ouvrier_id, date_ordre, quantite_prevue, statut_id, observations,
                                       cree_par_id, remise_validee_par_id, date_remise,
                                       quantite_bonne, quantite_ratee, main_oeuvre, cloture_saisie_par_id, date_saisie_cloture)
        SELECT v_numero, pg_temp.entrepot_principal(), CASE WHEN d.bonne IS NOT NULL THEN pg_temp.entrepot_principal() END,
               v_produit, o.id, CURRENT_DATE - d.jours, d.quantite, pg_temp.ref('statut_fabrication', 'BROUILLON'), d.obs,
               v_maker, CASE WHEN d.lame_remise IS NOT NULL THEN v_checker END,
               CASE WHEN d.lame_remise IS NOT NULL THEN CURRENT_TIMESTAMP END,
               d.bonne, d.ratee, d.main_oeuvre, CASE WHEN d.bonne IS NOT NULL THEN v_maker END,
               CASE WHEN d.bonne IS NOT NULL THEN CURRENT_TIMESTAMP END
        FROM ouvrier o WHERE o.nom = d.ouvrier
        RETURNING id INTO v_ordre;

        INSERT INTO ligne_ordre_fabrication (ordre_id, article_id, quantite_par_unite, quantite_remise, quantite_rendue, motif_ecart_id)
        SELECT v_ordre, ln.article_id, ln.quantite,
               CASE WHEN a.reference = 'ART-0001' THEN COALESCE(d.lame_remise, ln.quantite * d.quantite) ELSE ln.quantite * d.quantite END,
               CASE WHEN a.reference = 'ART-0001' THEN d.lame_rendue ELSE 0 END,
               CASE WHEN a.reference = 'ART-0001' AND d.statut = 'TERMINE' THEN pg_temp.ref('motif_ecart', 'CHUTE_MATIERE') END
        FROM ligne_nomenclature ln
        JOIN nomenclature n ON n.id = ln.nomenclature_id AND n.article_id = v_produit
        JOIN article a ON a.id = ln.article_id
        ORDER BY ln.id;

        IF d.lame_remise IS NOT NULL THEN
            FOR l IN SELECT * FROM ligne_ordre_fabrication WHERE ordre_id = v_ordre ORDER BY article_id LOOP
                UPDATE ligne_ordre_fabrication
                SET cout_unitaire = pg_temp.mouvement_of(l.article_id, 'SORTIE_FABRICATION', l.quantite_remise, NULL,
                                                         v_ordre, v_numero, v_checker)
                WHERE id = l.id;
            END LOOP;
        END IF;

        IF d.statut = 'TERMINE' THEN
            FOR l IN SELECT * FROM ligne_ordre_fabrication WHERE ordre_id = v_ordre AND quantite_rendue > 0 ORDER BY article_id LOOP
                PERFORM pg_temp.mouvement_of(l.article_id, 'RETOUR_MATIERE', l.quantite_rendue, l.cout_unitaire,
                                             v_ordre, v_numero, v_checker);
            END LOOP;
            SELECT SUM((quantite_remise - quantite_rendue) * cout_unitaire) INTO v_matieres
            FROM ligne_ordre_fabrication WHERE ordre_id = v_ordre;
            v_revient := ROUND((v_matieres + d.main_oeuvre) / d.bonne, 4);
            PERFORM pg_temp.mouvement_of(v_produit, 'ENTREE_FABRICATION', d.bonne, v_revient, v_ordre, v_numero, v_checker);
            UPDATE ordre_fabrication
            SET cout_matieres = ROUND(v_matieres, 2), cout_revient_unitaire = v_revient,
                cloture_validee_par_id = v_checker, date_cloture = CURRENT_TIMESTAMP
            WHERE id = v_ordre;
        END IF;

        UPDATE ordre_fabrication SET statut_id = pg_temp.ref('statut_fabrication', d.statut) WHERE id = v_ordre;
    END LOOP;
END
$dev$;

-- =====================================================================
-- Module Entrepots et inventaires : un second entrepot, un transfert, deux inventaires
--   DEV-T1 : reassort du magasin depuis l'entrepot principal
--   DEV-I1 : inventaire tournant de l'entrepot principal, valide (2 manches casses)
--   DEV-I2 : inventaire du magasin, a valider (1 beche manquante, 5 clous en surplus) : ses articles
--            sont geles dans le magasin, pas dans l'entrepot principal
-- =====================================================================

INSERT INTO entrepot (nom, adresse)
SELECT e.nom, e.adresse
FROM (VALUES ('Magasin Analakely', 'Analakely, Antananarivo')) AS e (nom, adresse)
WHERE NOT EXISTS (SELECT 1 FROM entrepot x WHERE LOWER(x.nom) = LOWER(e.nom));

DO $dev$
DECLARE
    d RECORD;
    l RECORD;
    v_stock RECORD;
    v_numero TEXT;
    v_transfert BIGINT;
    v_inventaire BIGINT;
    v_entrepot BIGINT;
    v_part NUMERIC;
    v_principal BIGINT := pg_temp.entrepot_principal();
    v_magasin BIGINT := (SELECT id FROM entrepot WHERE LOWER(nom) = LOWER('Magasin Analakely'));
    v_maker BIGINT := (SELECT id FROM utilisateur WHERE username = 'maker');
    v_checker BIGINT := (SELECT id FROM utilisateur WHERE username = 'checker');
BEGIN
    -- entrepot renomme ou devenu principal a la main : pas d'exemple
    IF v_magasin IS NULL OR v_magasin = v_principal THEN
        RETURN;
    END IF;

    CREATE TEMP TABLE dev_transfert ON COMMIT DROP AS
    SELECT a.id AS article_id, x.quantite
    FROM (VALUES ('ART-0003', 8), ('ART-0004', 300), ('ART-0008', 4)) AS x (reference, quantite)
    JOIN article a ON a.reference = x.reference;

    IF NOT EXISTS (SELECT 1 FROM transfert WHERE observations = 'DEV-T1 Réassort du magasin')
       AND NOT EXISTS (SELECT 1 FROM dev_transfert t
                       LEFT JOIN stock_entrepot s ON s.article_id = t.article_id AND s.entrepot_id = v_principal
                       WHERE COALESCE(s.quantite, 0) < t.quantite) THEN
        INSERT INTO numerotation (prefixe, annee, dernier)
        VALUES ('TR', EXTRACT(YEAR FROM CURRENT_DATE)::INT, 1)
        ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = numerotation.dernier + 1
        RETURNING 'TR-' || annee || '-' || LPAD(dernier::TEXT, 4, '0') INTO v_numero;
        INSERT INTO transfert (numero, date_transfert, source_id, destination_id, observations, saisi_par_id)
        VALUES (v_numero, CURRENT_DATE, v_principal, v_magasin, 'DEV-T1 Réassort du magasin', v_maker)
        RETURNING id INTO v_transfert;
        FOR l IN SELECT * FROM dev_transfert ORDER BY article_id LOOP
            INSERT INTO ligne_transfert (transfert_id, article_id, quantite) VALUES (v_transfert, l.article_id, l.quantite);
            SELECT quantite, cmup INTO v_stock FROM stock WHERE article_id = l.article_id;
            v_part := pg_temp.varier_entrepot(l.article_id, v_principal, -l.quantite, CURRENT_TIMESTAMP::TIMESTAMP);
            INSERT INTO mouvement_stock (article_id, entrepot_id, type_mouvement_id, quantite, cout_unitaire, quantite_apres,
                                         quantite_apres_entrepot, cmup_apres, reference, transfert_id, utilisateur_id)
            VALUES (l.article_id, v_principal, pg_temp.ref('type_mouvement', 'TRANSFERT_SORTIE'), l.quantite, v_stock.cmup,
                    v_stock.quantite, v_part, v_stock.cmup, v_numero, v_transfert, v_maker);
            v_part := pg_temp.varier_entrepot(l.article_id, v_magasin, l.quantite, CURRENT_TIMESTAMP::TIMESTAMP);
            INSERT INTO mouvement_stock (article_id, entrepot_id, type_mouvement_id, quantite, cout_unitaire, quantite_apres,
                                         quantite_apres_entrepot, cmup_apres, reference, transfert_id, utilisateur_id)
            VALUES (l.article_id, v_magasin, pg_temp.ref('type_mouvement', 'TRANSFERT_ENTREE'), l.quantite, v_stock.cmup,
                    v_stock.quantite, v_part, v_stock.cmup, v_numero, v_transfert, v_maker);
        END LOOP;
    END IF;

    FOR d IN SELECT * FROM (VALUES
            ('DEV-I1 Contrôle des manches et rivets', TRUE,  'TOURNANT', 'VALIDE',    2),
            ('DEV-I2 Comptage du magasin',            FALSE, 'COMPLET',  'A_VALIDER', 0)
         ) AS t (obs, principal, type, statut, jours)
    LOOP
        v_entrepot := CASE WHEN d.principal THEN v_principal ELSE v_magasin END;
        CONTINUE WHEN EXISTS (SELECT 1 FROM inventaire WHERE observations = d.obs);

        CREATE TEMP TABLE dev_ligne AS
        SELECT s.article_id, s.quantite, k.cmup, x.ecart, x.motif, x.commentaire
        FROM (VALUES
                ('DEV-I1 Contrôle des manches et rivets', 'ART-0002', -2, 'CASSE', '2 manches fendus'),
                ('DEV-I1 Contrôle des manches et rivets', 'ART-0006',  0, NULL,    NULL),
                ('DEV-I2 Comptage du magasin',            'ART-0003', -1, 'VOL_PERTE',   'Introuvable après recomptage'),
                ('DEV-I2 Comptage du magasin',            'ART-0004',  5, 'ERREUR_RECEPTION', NULL),
                ('DEV-I2 Comptage du magasin',            'ART-0008',  0, NULL,    NULL)
             ) AS x (obs, reference, ecart, motif, commentaire)
        JOIN article a        ON a.reference = x.reference
        JOIN stock k          ON k.article_id = a.id
        JOIN stock_entrepot s ON s.article_id = a.id AND s.entrepot_id = v_entrepot
        WHERE x.obs = d.obs;

        -- base deja utilisee : stock trop bas ou article deja en cours d'inventaire, l'exemple est ignore
        IF NOT EXISTS (SELECT 1 FROM dev_ligne) OR EXISTS (SELECT 1 FROM dev_ligne WHERE quantite + ecart < 0)
           OR EXISTS (SELECT 1 FROM ligne_inventaire li JOIN inventaire i ON i.id = li.inventaire_id
                      JOIN dev_ligne x ON x.article_id = li.article_id
                      WHERE i.entrepot_id = v_entrepot
                        AND i.statut_id IN (pg_temp.ref('statut_inventaire', 'EN_COMPTAGE'),
                                            pg_temp.ref('statut_inventaire', 'A_VALIDER'))) THEN
            DROP TABLE dev_ligne;
            CONTINUE;
        END IF;

        INSERT INTO numerotation (prefixe, annee, dernier)
        VALUES ('INV', EXTRACT(YEAR FROM CURRENT_DATE - d.jours)::INT, 1)
        ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = numerotation.dernier + 1
        RETURNING 'INV-' || annee || '-' || LPAD(dernier::TEXT, 4, '0') INTO v_numero;
        INSERT INTO inventaire (numero, type_inventaire_id, entrepot_id, date_inventaire, statut_id, observations,
                                cree_par_id, compte_par_id, date_soumission, valide_par_id, date_validation)
        VALUES (v_numero, pg_temp.ref('type_inventaire', d.type), v_entrepot, CURRENT_DATE - d.jours,
                pg_temp.ref('statut_inventaire', d.statut), d.obs, v_maker, v_maker, CURRENT_TIMESTAMP,
                CASE WHEN d.statut = 'VALIDE' THEN v_checker END,
                CASE WHEN d.statut = 'VALIDE' THEN CURRENT_TIMESTAMP END)
        RETURNING id INTO v_inventaire;

        FOR l IN SELECT * FROM dev_ligne ORDER BY article_id LOOP
            INSERT INTO ligne_inventaire (inventaire_id, article_id, quantite_theorique, cmup, quantite_comptee, motif_ecart_id, commentaire)
            VALUES (v_inventaire, l.article_id, l.quantite, l.cmup, l.quantite + l.ecart, pg_temp.ref('motif_ecart', l.motif), l.commentaire);
            -- comme StockService.ajusterInventaire : l'ecart entre ou sort au CMUP, sans le modifier
            IF d.statut = 'VALIDE' AND l.ecart <> 0 THEN
                UPDATE stock SET quantite = quantite + l.ecart, date_maj = CURRENT_TIMESTAMP
                WHERE article_id = l.article_id RETURNING quantite, cmup INTO v_stock;
                v_part := pg_temp.varier_entrepot(l.article_id, v_entrepot, l.ecart, CURRENT_TIMESTAMP::TIMESTAMP);
                INSERT INTO mouvement_stock (article_id, entrepot_id, type_mouvement_id, quantite, cout_unitaire, quantite_apres,
                                             quantite_apres_entrepot, cmup_apres, reference, inventaire_id, utilisateur_id)
                VALUES (l.article_id, v_entrepot,
                        pg_temp.ref('type_mouvement', CASE WHEN l.ecart > 0 THEN 'AJUSTEMENT_POSITIF' ELSE 'AJUSTEMENT_NEGATIF' END),
                        ABS(l.ecart), v_stock.cmup, v_stock.quantite, v_part, v_stock.cmup, v_numero, v_inventaire, v_checker);
            END IF;
        END LOOP;
        DROP TABLE dev_ligne;
    END LOOP;
END
$dev$;

-- =====================================================================
-- Module 6 : credit fournisseur
--   Quincaillerie Andravoahangy : 30 jours, plafond 500 000 Ar
--   Fer et Acier Tana : au comptant ; Scierie Ambohimanarina : 15 jours
--   Commandes de ce script : taux de TVA fige et delai du fournisseur recopies
--   CA-2026-0002 : acompte de 300 000 Ar (MVola) avant reception -> avance versee
--   DEV-R1 : delai ramene a 0 sur la commande (reception d'hier) ; un cheque rejete
--            (annule par admin) puis 50 000 Ar en especes -> en retard
-- Repere de rejeu : la reference DEV-PF des paiements.
-- =====================================================================
DO $dev$
DECLARE
    v_admin BIGINT := (SELECT id FROM utilisateur WHERE username = 'admin');
    v_acheteur BIGINT := (SELECT id FROM utilisateur WHERE username = 'acheteur');
    v_ca2 BIGINT := (SELECT id FROM commande_achat WHERE numero = 'CA-2026-0002');
    v_r1 BIGINT := (SELECT id FROM commande_achat WHERE observations = 'DEV-R1 Clous et rivets');
BEGIN
    IF EXISTS (SELECT 1 FROM paiement_fournisseur WHERE reference LIKE 'DEV-PF%') THEN
        RETURN;
    END IF;

    UPDATE fournisseur f SET delai_paiement_jours = x.delai, plafond_credit = x.plafond
    FROM (VALUES ('Quincaillerie Andravoahangy', 30, 500000::NUMERIC),
                 ('Fer et Acier Tana',            0, NULL),
                 ('Scierie Ambohimanarina',      15, NULL)) AS x (nom, delai, plafond)
    WHERE f.nom = x.nom;

    UPDATE commande_achat c
    SET taux_tva = COALESCE((SELECT p.taux_tva FROM parametre p ORDER BY p.id LIMIT 1), 0),
        delai_paiement_jours = f.delai_paiement_jours
    FROM fournisseur f
    WHERE f.id = c.fournisseur_id AND c.montant_paye = 0
      AND (c.numero LIKE 'CA-2026-000_' OR c.observations LIKE 'DEV-R_ %');
    UPDATE commande_achat SET delai_paiement_jours = 0 WHERE id = v_r1;

    IF v_ca2 IS NOT NULL THEN
        INSERT INTO paiement_fournisseur (commande_id, date_paiement, montant, mode_paiement_id, reference, saisi_par_id)
        SELECT v_ca2, c.date_commande, 300000, pg_temp.ref('mode_paiement', 'MVOLA'), 'DEV-PF1 acompte', v_acheteur
        FROM commande_achat c WHERE c.id = v_ca2;
        UPDATE commande_achat SET montant_paye = montant_paye + 300000 WHERE id = v_ca2;
    END IF;

    IF v_r1 IS NOT NULL THEN
        INSERT INTO paiement_fournisseur (commande_id, date_paiement, montant, mode_paiement_id, reference, saisi_par_id,
                                          annule, motif_annulation, annule_par_id, date_annulation)
        VALUES (v_r1, CURRENT_DATE, 100000, pg_temp.ref('mode_paiement', 'CHEQUE'), 'DEV-PF2 chèque 0042', v_acheteur,
                TRUE, 'Chèque rejeté par la banque', v_admin, CURRENT_TIMESTAMP);
        INSERT INTO paiement_fournisseur (commande_id, date_paiement, montant, mode_paiement_id, reference, saisi_par_id)
        VALUES (v_r1, CURRENT_DATE, 50000, pg_temp.ref('mode_paiement', 'ESPECES'), 'DEV-PF3', v_acheteur);
        UPDATE commande_achat SET montant_paye = montant_paye + 50000 WHERE id = v_r1;
    END IF;
END
$dev$;
