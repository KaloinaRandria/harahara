-- =====================================================================
-- SIMULATION : profil dev UNIQUEMENT (dossier db/simulation, absent de uat et prod).
--
-- 12 mois d'activite, relatifs a la date du jour, pour alimenter le tableau de bord :
--   - articles SIM-xxxx (separes des ART-xxxx : l'historique de ceux-ci reste intact) ;
--   - chaque mois : commandes recues et entrees en stock ; tous les 3 jours environ : un ordre de
--     fabrication termine (rebut, ecarts de matiere) ; chaque jour ouvre : des ventes ;
--   - comptant paye le jour meme, credit paye plus tard ou encore du ; quelques avoirs rembourses.
--
-- Dans une journee : reception 7 h, remise des matieres 8 h, ventes 10 h, avoirs 16 h, cloture 17 h.
-- Les mouvements sont donc ecrits dans l'ordre chronologique de chaque article.
-- Les numeros passent par la table numerotation, comme dans l'application.
-- Tirage fixe (setseed) ; ne s'execute qu'une fois : rien a faire si SIM-0001 est deja en stock.
-- =====================================================================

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

CREATE OR REPLACE FUNCTION pg_temp.sim_numero(p_prefixe TEXT, p_date DATE) RETURNS TEXT AS $f$
    INSERT INTO numerotation (prefixe, annee, dernier) VALUES (p_prefixe, EXTRACT(YEAR FROM p_date)::INT, 1)
    ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = numerotation.dernier + 1
    RETURNING prefixe || '-' || annee || '-' || LPAD(dernier::TEXT, 4, '0');
$f$ LANGUAGE sql;

-- Mouvement comme StockService : une sortie se fait au CMUP, une entree le recalcule. Retourne le cout.
CREATE OR REPLACE FUNCTION pg_temp.sim_mouvement(p_article BIGINT, p_type TEXT, p_qte NUMERIC, p_cout NUMERIC,
                                                 p_quand TIMESTAMP, p_reference TEXT, p_utilisateur BIGINT,
                                                 p_vente BIGINT DEFAULT NULL, p_avoir BIGINT DEFAULT NULL,
                                                 p_reception BIGINT DEFAULT NULL, p_ordre BIGINT DEFAULT NULL)
RETURNS NUMERIC AS $f$
DECLARE
    v_cout NUMERIC := p_cout;
    v_stock RECORD;
BEGIN
    IF p_type LIKE 'SORTIE%' THEN
        UPDATE stock SET quantite = quantite - p_qte, date_maj = p_quand
        WHERE article_id = p_article RETURNING quantite, cmup INTO v_stock;
        v_cout := v_stock.cmup;
    ELSE
        UPDATE stock SET cmup = ROUND((quantite * cmup + p_qte * v_cout) / (quantite + p_qte), 4),
                         quantite = quantite + p_qte, date_maj = p_quand
        WHERE article_id = p_article RETURNING quantite, cmup INTO v_stock;
    END IF;
    INSERT INTO mouvement_stock (article_id, entrepot_id, quantite_apres_entrepot, type_mouvement_id, quantite, cout_unitaire, quantite_apres, cmup_apres,
                                 reference, utilisateur_id, date_mouvement, vente_id, avoir_id, reception_id, ordre_fabrication_id)
    VALUES (p_article, pg_temp.entrepot_principal(),
            pg_temp.varier_entrepot(p_article, pg_temp.entrepot_principal(),
                                    CASE WHEN p_type LIKE 'SORTIE%' THEN -p_qte ELSE p_qte END, p_quand), pg_temp.ref('type_mouvement', p_type), p_qte, v_cout, v_stock.quantite, v_stock.cmup,
            p_reference, p_utilisateur, p_quand, p_vente, p_avoir, p_reception, p_ordre);
    RETURN v_cout;
END
$f$ LANGUAGE plpgsql;

DO $sim$
DECLARE
    v_debut DATE := (date_trunc('month', CURRENT_DATE) - INTERVAL '13 months')::DATE;
    v_jour DATE;
    v_maker BIGINT := (SELECT id FROM utilisateur WHERE username = 'maker');
    v_checker BIGINT := (SELECT id FROM utilisateur WHERE username = 'checker');
    v_vendeur BIGINT := (SELECT id FROM utilisateur WHERE username = 'vendeur');
    v_tva NUMERIC := (SELECT taux_tva FROM parametre WHERE id = 1);
    v_activite NUMERIC;
    v_hausse NUMERIC;
    v_numero TEXT;
    v_commande BIGINT;
    v_reception BIGINT;
    v_ligne BIGINT;
    v_ordre BIGINT;
    v_vente BIGINT;
    v_avoir BIGINT;
    v_qte NUMERIC;
    v_prix NUMERIC;
    v_remise NUMERIC;
    v_cout NUMERIC;
    v_dispo NUMERIC;
    v_ratee NUMERIC;
    v_main NUMERIC;
    v_lame_plus NUMERIC;
    v_matieres NUMERIC;
    v_revient NUMERIC;
    v_ht NUMERIC;
    v_ttc NUMERIC;
    v_paiement DATE;
    v_mode TEXT;
    f RECORD;
    a RECORD;
    l RECORD;
    c RECORD;
    p RECORD;
BEGIN
    IF EXISTS (SELECT 1 FROM stock s JOIN article x ON x.id = s.article_id WHERE x.reference = 'SIM-0001') THEN
        RETURN;
    END IF;
    PERFORM setseed(0.42);

    -- ===== Catalogue : cout = achat a l'unite de stock ; cible = stock vise apres la reception du mois =====
    CREATE TEMP TABLE sim_article (
        reference TEXT, designation TEXT, type TEXT, unite TEXT, paquet NUMERIC, fournisseur TEXT,
        cout NUMERIC, cible NUMERIC, prix NUMERIC, prix_paquet NUMERIC, article_id BIGINT
    ) ON COMMIT DROP;
    INSERT INTO sim_article VALUES
        ('SIM-0001', 'Plat acier trempé',       'MATIERE_PREMIERE', 'KG',    NULL, 'Fer et Acier Tana',           4600, 750,   NULL,  NULL),
        ('SIM-0002', 'Manche eucalyptus long',  'MATIERE_PREMIERE', 'PIECE', NULL, 'Scierie Ambohimanarina',      3000, 420,   NULL,  NULL),
        ('SIM-0003', 'Rivets 6 mm',             'MATIERE_PREMIERE', 'PIECE', 50,   'Quincaillerie Andravoahangy',  150, 900,   NULL,  NULL),
        ('SIM-0004', 'Angady',                  'PRODUIT_FINI',     'PIECE', NULL, NULL,                         15500, 30,    24000, NULL),
        ('SIM-0005', 'Pioche',                  'PRODUIT_FINI',     'PIECE', NULL, NULL,                         17500, 25,    28000, NULL),
        ('SIM-0006', 'Faucille',                'PRODUIT_FINI',     'PIECE', NULL, NULL,                          9000, 25,    14500, NULL),
        ('SIM-0007', 'Arrosoir 10 L',           'NEGOCE',           'PIECE', NULL, 'Quincaillerie Andravoahangy', 11000, 60,   16000, NULL),
        ('SIM-0008', 'Clous 10 cm',             'NEGOCE',           'PIECE', 100,  'Quincaillerie Andravoahangy',   140, 6000,  190, 17500),
        ('SIM-0009', 'Brouette 80 L',           'NEGOCE',           'PIECE', NULL, 'Fer et Acier Tana',          95000, 14,  128000, NULL);

    INSERT INTO article (reference, designation, type_article_id, unite_id, unite_achat_id, quantite_par_unite_achat,
                         description, prix_vente_ht, prix_vente_conditionnement_ht, date_creation)
    SELECT s.reference, s.designation, pg_temp.ref('type_article', s.type), pg_temp.ref('unite', s.unite),
           CASE WHEN s.paquet IS NOT NULL THEN pg_temp.ref('unite', 'PAQUET') END, s.paquet,
           'Article de simulation', s.prix, s.prix_paquet, v_debut
    FROM sim_article s ORDER BY s.reference;
    UPDATE sim_article s SET article_id = x.id FROM article x WHERE x.reference = s.reference;

    INSERT INTO stock (article_id, quantite, cmup) SELECT article_id, 0, cout FROM sim_article;
    PERFORM pg_temp.sim_mouvement(s.article_id, 'STOCK_INITIAL', s.cible, s.cout, v_debut + TIME '06:00', 'STOCK-INITIAL', v_checker)
    FROM sim_article s ORDER BY s.reference;

    INSERT INTO nomenclature (article_id, modifie_par_id, date_modification)
    SELECT article_id, v_maker, v_debut FROM sim_article WHERE type = 'PRODUIT_FINI';
    INSERT INTO ligne_nomenclature (nomenclature_id, article_id, quantite)
    SELECT n.id, m.article_id, r.quantite
    FROM (VALUES ('SIM-0004', 'SIM-0001', 2),   ('SIM-0004', 'SIM-0002', 1), ('SIM-0004', 'SIM-0003', 2),
                 ('SIM-0005', 'SIM-0001', 2.5), ('SIM-0005', 'SIM-0002', 1), ('SIM-0005', 'SIM-0003', 2),
                 ('SIM-0006', 'SIM-0001', 0.8), ('SIM-0006', 'SIM-0003', 2)) AS r (produit, matiere, quantite)
    JOIN sim_article x  ON x.reference = r.produit
    JOIN nomenclature n ON n.article_id = x.article_id
    JOIN sim_article m  ON m.reference = r.matiere;

    -- ===== Clients : poids = part des ventes =====
    CREATE TEMP TABLE sim_client (nom TEXT, type TEXT, nif TEXT, plafond NUMERIC, client_id BIGINT) ON COMMIT DROP;
    INSERT INTO sim_client VALUES
        ('Agri-Outils Antsirabe',     'PROFESSIONNEL', '4100000001', 4000000),
        ('Quincaillerie Mahamasina',  'PROFESSIONNEL', '4100000002', 3000000),
        ('Coopérative Alaotra',       'PROFESSIONNEL', '4100000003', 2000000),
        ('Ferme Imerintsiatosika',    'PROFESSIONNEL', '4100000004', 1000000),
        ('Rasolofo Naina',            'PARTICULIER',   NULL,         0),
        ('Razafy Lalao',              'PARTICULIER',   NULL,         0);
    INSERT INTO client (nom, type_client_id, nif, stat, plafond_credit, observations, date_creation)
    SELECT s.nom, pg_temp.ref('type_client', s.type), s.nif, CASE WHEN s.nif IS NOT NULL THEN 'STAT ' || s.nif END,
           s.plafond, 'Client de simulation', v_debut
    FROM sim_client s
    WHERE NOT EXISTS (SELECT 1 FROM client x WHERE LOWER(x.nom) = LOWER(s.nom));
    UPDATE sim_client s SET client_id = x.id FROM client x WHERE LOWER(x.nom) = LOWER(s.nom);

    -- ===================== Jour par jour, jusqu'a hier =====================
    FOR v_jour IN SELECT generate_series(v_debut, CURRENT_DATE - 1, INTERVAL '1 day')::DATE LOOP
        CONTINUE WHEN EXTRACT(ISODOW FROM v_jour) = 7;
        -- croissance sur l'annee, et pic avant la saison des pluies (octobre a decembre)
        v_activite := (0.75 + 0.5 * (v_jour - v_debut) / 390.0)
                      * CASE WHEN EXTRACT(MONTH FROM v_jour) IN (10, 11, 12) THEN 1.35
                             WHEN EXTRACT(MONTH FROM v_jour) IN (2, 3) THEN 0.75 ELSE 1 END;
        -- les prix d'achat montent d'environ 6 % sur la periode
        v_hausse := 1 + 0.06 * (v_jour - v_debut) / 390.0;

        -- ----- 7 h : reapprovisionnement, un fournisseur par jour, deux fois par mois -----
        FOR f IN SELECT x.nom, o.id FROM (VALUES (2, 'Fer et Acier Tana'), (3, 'Scierie Ambohimanarina'),
                                                 (4, 'Quincaillerie Andravoahangy')) AS x (rang, nom)
                 JOIN fournisseur o ON o.nom = x.nom
                 WHERE x.rang = EXTRACT(ISODOW FROM v_jour) AND EXTRACT(WEEK FROM v_jour)::INT % 2 = 0
        LOOP
            CONTINUE WHEN NOT EXISTS (SELECT 1 FROM sim_article s JOIN stock k ON k.article_id = s.article_id
                                      WHERE s.fournisseur = f.nom AND s.cible - k.quantite >= COALESCE(s.paquet, 1));
            v_numero := pg_temp.sim_numero('CA', v_jour - 6);
            INSERT INTO commande_achat (numero, fournisseur_id, date_commande, date_livraison_prevue, statut_id,
                                        observations, cree_par_id, date_creation)
            VALUES (v_numero, f.id, v_jour - 6, v_jour, pg_temp.ref('statut_commande', 'RECUE'), 'Simulation', v_maker, v_jour - 6)
            RETURNING id INTO v_commande;
            v_numero := pg_temp.sim_numero('BR', v_jour);
            INSERT INTO reception (numero, commande_id, entrepot_id, date_reception, statut_id, saisi_par_id, date_saisie, valide_par_id, date_validation)
            VALUES (v_numero, v_commande, pg_temp.entrepot_principal(), v_jour, pg_temp.ref('statut_reception', 'VALIDEE'), v_maker, v_jour + TIME '06:30',
                    v_checker, v_jour + TIME '07:00')
            RETURNING id INTO v_reception;

            FOR a IN SELECT s.*, k.quantite AS en_stock, x.unite_id, x.unite_achat_id
                     FROM sim_article s JOIN stock k ON k.article_id = s.article_id JOIN article x ON x.id = s.article_id
                     WHERE s.fournisseur = f.nom AND s.cible - k.quantite >= COALESCE(s.paquet, 1) ORDER BY s.reference
            LOOP
                v_qte := CEIL((a.cible - a.en_stock) / COALESCE(a.paquet, 1));
                v_prix := ROUND(a.cout * COALESCE(a.paquet, 1) * v_hausse * (0.97 + 0.06 * random())::NUMERIC, -1);
                INSERT INTO ligne_commande_achat (commande_id, article_id, unite_commande_id, quantite_par_unite,
                                                  quantite_commandee, prix_unitaire, quantite_recue)
                VALUES (v_commande, a.article_id, COALESCE(a.unite_achat_id, a.unite_id), COALESCE(a.paquet, 1), v_qte, v_prix, v_qte)
                RETURNING id INTO v_ligne;
                INSERT INTO ligne_reception (reception_id, ligne_commande_id, quantite_recue) VALUES (v_reception, v_ligne, v_qte);
                PERFORM pg_temp.sim_mouvement(a.article_id, 'ENTREE_ACHAT', v_qte * COALESCE(a.paquet, 1),
                                              ROUND(v_prix / COALESCE(a.paquet, 1), 4), v_jour + TIME '07:00', v_numero,
                                              v_checker, p_reception => v_reception);
            END LOOP;
            UPDATE commande_achat SET montant_total = (SELECT SUM(quantite_commandee * prix_unitaire)
                                                       FROM ligne_commande_achat WHERE commande_id = v_commande)
            WHERE id = v_commande;
        END LOOP;

        -- ----- 10 h : ventes -----
        FOR i IN 1..FLOOR(v_activite * 1.3 + random())::INT LOOP
            SELECT * INTO c FROM sim_client ORDER BY random() LIMIT 1;
            INSERT INTO vente (client_id, entrepot_id, date_vente, statut_id, taux_tva, observations, vendeur_id, date_creation)
            VALUES (c.client_id, pg_temp.entrepot_principal(), v_jour, pg_temp.ref('statut_vente', 'BROUILLON'), v_tva, 'Simulation', v_vendeur, v_jour + TIME '10:00')
            RETURNING id INTO v_vente;

            FOR a IN SELECT s.*, x.unite_id, x.unite_achat_id FROM sim_article s JOIN article x ON x.id = s.article_id
                     WHERE s.prix IS NOT NULL ORDER BY random() LIMIT 1 + FLOOR(random() * 3)::INT
            LOOP
                SELECT quantite INTO v_dispo FROM stock WHERE article_id = a.article_id;
                -- clous au paquet ; un professionnel prend plus qu'un particulier
                v_qte := CASE a.reference WHEN 'SIM-0009' THEN 1 WHEN 'SIM-0008' THEN 1 + FLOOR(random() * 6)
                                          ELSE 1 + FLOOR(random() * CASE WHEN c.plafond > 0 THEN 8 ELSE 3 END) END;
                v_qte := LEAST(v_qte, FLOOR(v_dispo / COALESCE(a.paquet, 1)));
                CONTINUE WHEN v_qte < 1;
                v_remise := CASE WHEN c.plafond > 0 AND random() < 0.3 THEN 5 ELSE 0 END;
                v_prix := ROUND(COALESCE(a.prix_paquet, a.prix) * (1 - v_remise / 100), 2);
                INSERT INTO ligne_vente (vente_id, article_id, unite_vente_id, quantite_par_unite, quantite,
                                         prix_catalogue_ht, remise_pct, prix_unitaire_ht, montant_ht)
                VALUES (v_vente, a.article_id, COALESCE(a.unite_achat_id, a.unite_id), COALESCE(a.paquet, 1), v_qte,
                        COALESCE(a.prix_paquet, a.prix), v_remise, v_prix, v_qte * v_prix);
            END LOOP;
            IF NOT EXISTS (SELECT 1 FROM ligne_vente WHERE vente_id = v_vente) THEN
                DELETE FROM vente WHERE id = v_vente;
                CONTINUE;
            END IF;

            v_numero := pg_temp.sim_numero('FV', v_jour);
            FOR l IN SELECT * FROM ligne_vente WHERE vente_id = v_vente ORDER BY article_id LOOP
                UPDATE ligne_vente
                SET cout_unitaire = pg_temp.sim_mouvement(l.article_id, 'SORTIE_VENTE', l.quantite * l.quantite_par_unite, NULL,
                                                          v_jour + TIME '10:00', v_numero, v_vendeur, p_vente => v_vente)
                WHERE id = l.id;
            END LOOP;
            UPDATE vente x
            SET numero = v_numero, statut_id = pg_temp.ref('statut_vente', 'VALIDEE'), date_validation = v_jour + TIME '10:00',
                total_brut_ht = t.brut, total_ht = t.ht, total_remise = t.brut - t.ht,
                total_tva = ROUND(t.ht * v_tva / 100), total_ttc = t.ht + ROUND(t.ht * v_tva / 100),
                cout_total = t.cout, marge_totale = t.ht - t.cout
            FROM (SELECT ROUND(SUM(quantite * prix_catalogue_ht)) AS brut, ROUND(SUM(montant_ht)) AS ht,
                         ROUND(SUM(quantite * quantite_par_unite * cout_unitaire)) AS cout
                  FROM ligne_vente WHERE vente_id = v_vente) t
            WHERE x.id = v_vente
            RETURNING x.total_ttc INTO v_ttc;

            -- comptant : le jour meme ; credit : 10 a 45 jours plus tard (encore du si cette date n'est pas passee),
            -- et 3 % des factures a credit ne sont payees qu'a moitie
            v_paiement := v_jour + CASE WHEN c.plafond > 0 THEN 10 + FLOOR(random() * 36)::INT ELSE 0 END;
            IF v_paiement < CURRENT_DATE THEN
                v_mode := CASE WHEN c.plafond > 0 THEN (ARRAY['VIREMENT', 'CHEQUE', 'MVOLA'])[1 + FLOOR(random() * 3)::INT]
                               ELSE (ARRAY['ESPECES', 'ESPECES', 'MVOLA', 'ORANGE_MONEY'])[1 + FLOOR(random() * 4)::INT] END;
                v_prix := CASE WHEN c.plafond > 0 AND random() < 0.03 THEN ROUND(v_ttc / 2) ELSE v_ttc END;
                INSERT INTO paiement (vente_id, date_paiement, montant, mode_paiement_id, reference, saisi_par_id, date_saisie)
                VALUES (v_vente, v_paiement, v_prix, pg_temp.ref('mode_paiement', v_mode),
                        CASE WHEN v_mode <> 'ESPECES' THEN 'SIM-' || v_vente END, v_vendeur, v_paiement + TIME '11:00');
                UPDATE vente SET montant_paye = v_prix WHERE id = v_vente;
            END IF;
        END LOOP;

        -- ----- 16 h : parfois, une piece rendue sur une facture comptant recente, remboursee aussitot -----
        IF random() < 0.06 THEN
            SELECT v.id AS vente_id, v.montant_paye, lv.id AS ligne_id, lv.article_id, lv.prix_unitaire_ht,
                   lv.quantite_par_unite, lv.cout_unitaire INTO p
            FROM vente v
            JOIN client k       ON k.id = v.client_id AND k.plafond_credit = 0
            JOIN ligne_vente lv ON lv.vente_id = v.id
            WHERE v.observations = 'Simulation' AND v.montant_paye = v.total_ttc AND v.montant_avoirs = 0
              AND v.date_vente BETWEEN v_jour - 10 AND v_jour - 1
              AND lv.quantite > 1
            ORDER BY random() LIMIT 1;
            IF FOUND THEN
                v_ht := ROUND(p.prix_unitaire_ht);
                v_ttc := v_ht + ROUND(v_ht * v_tva / 100);
                v_numero := pg_temp.sim_numero('AV', v_jour);
                INSERT INTO avoir (numero, vente_id, entrepot_id, date_avoir, motif, taux_tva, total_ht, total_tva, total_ttc, cout_total,
                                   saisi_par_id, date_creation)
                VALUES (v_numero, p.vente_id, pg_temp.entrepot_principal(), v_jour, 'Retour client', v_tva, v_ht, v_ttc - v_ht, v_ttc,
                        ROUND(p.quantite_par_unite * p.cout_unitaire), v_checker, v_jour + TIME '16:00')
                RETURNING id INTO v_avoir;
                INSERT INTO ligne_avoir (avoir_id, ligne_vente_id, quantite, montant_ht, retour_stock)
                VALUES (v_avoir, p.ligne_id, 1, v_ht, TRUE);
                UPDATE ligne_vente SET quantite_avoir = 1 WHERE id = p.ligne_id;
                PERFORM pg_temp.sim_mouvement(p.article_id, 'RETOUR_VENTE', p.quantite_par_unite, p.cout_unitaire,
                                              v_jour + TIME '16:00', v_numero, v_checker, p_vente => p.vente_id, p_avoir => v_avoir);
                INSERT INTO remboursement (vente_id, date_remboursement, montant, mode_paiement_id, saisi_par_id, date_saisie)
                VALUES (p.vente_id, v_jour, v_ttc, pg_temp.ref('mode_paiement', 'ESPECES'), v_checker, v_jour + TIME '16:30');
                UPDATE vente SET montant_avoirs = v_ttc, montant_rembourse = v_ttc WHERE id = p.vente_id;
            END IF;
        END IF;

        -- ----- 8 h a 17 h : fabrication du produit le plus bas par rapport a sa cible -----
        SELECT s.*, k.quantite AS en_stock INTO a
        FROM sim_article s JOIN stock k ON k.article_id = s.article_id
        WHERE s.type = 'PRODUIT_FINI' ORDER BY k.quantite / s.cible LIMIT 1;
        IF a.en_stock < a.cible * 0.6 * v_activite THEN
            v_qte := 10 + FLOOR(random() * 11);
            -- 3 lots sur 10 consomment un peu trop d'acier
            v_lame_plus := CASE WHEN random() < 0.3 THEN 0.5 + FLOOR(random() * 4) / 2 ELSE 0 END;
            IF NOT EXISTS (SELECT 1 FROM nomenclature n JOIN ligne_nomenclature ln ON ln.nomenclature_id = n.id
                           JOIN stock k ON k.article_id = ln.article_id
                           WHERE n.article_id = a.article_id AND k.quantite < ln.quantite * v_qte + 3) THEN
                v_ratee := CASE WHEN random() < 0.45 THEN 1 + FLOOR(random() * 2) ELSE 0 END;
                v_main := v_qte * 2000;
                v_numero := pg_temp.sim_numero('OF', v_jour);
                INSERT INTO ordre_fabrication (numero, entrepot_id, entrepot_produit_id, article_id, ouvrier_id, date_ordre, quantite_prevue, statut_id, observations,
                                               cree_par_id, date_creation, remise_validee_par_id, date_remise, quantite_bonne,
                                               quantite_ratee, main_oeuvre, cloture_saisie_par_id, date_saisie_cloture)
                SELECT v_numero, pg_temp.entrepot_principal(), pg_temp.entrepot_principal(), a.article_id, o.id, v_jour, v_qte, pg_temp.ref('statut_fabrication', 'EN_COURS'), 'Simulation',
                       v_maker, v_jour + TIME '07:30', v_checker, v_jour + TIME '08:00', v_qte - v_ratee,
                       v_ratee, v_main, v_maker, v_jour + TIME '16:45'
                FROM ouvrier o WHERE o.actif ORDER BY random() LIMIT 1
                RETURNING id INTO v_ordre;

                FOR l IN SELECT ln.*, s.reference FROM nomenclature n JOIN ligne_nomenclature ln ON ln.nomenclature_id = n.id
                         JOIN sim_article s ON s.article_id = ln.article_id
                         WHERE n.article_id = a.article_id ORDER BY ln.article_id
                LOOP
                    v_dispo := l.quantite * v_qte + CASE WHEN l.reference = 'SIM-0001' THEN v_lame_plus ELSE 0 END;
                    v_cout := pg_temp.sim_mouvement(l.article_id, 'SORTIE_FABRICATION', v_dispo, NULL, v_jour + TIME '08:00',
                                                    v_numero, v_checker, p_ordre => v_ordre);
                    INSERT INTO ligne_ordre_fabrication (ordre_id, article_id, quantite_par_unite, quantite_remise, cout_unitaire, motif_ecart_id)
                    VALUES (v_ordre, l.article_id, l.quantite, v_dispo, v_cout,
                            CASE WHEN l.reference = 'SIM-0001' AND v_lame_plus > 0 THEN pg_temp.ref('motif_ecart', 'CHUTE_MATIERE') END);
                END LOOP;

                SELECT SUM(quantite_remise * cout_unitaire) INTO v_matieres FROM ligne_ordre_fabrication WHERE ordre_id = v_ordre;
                v_revient := ROUND((v_matieres + v_main) / (v_qte - v_ratee), 4);
                PERFORM pg_temp.sim_mouvement(a.article_id, 'ENTREE_FABRICATION', v_qte - v_ratee, v_revient, v_jour + TIME '17:00',
                                              v_numero, v_checker, p_ordre => v_ordre);
                UPDATE ordre_fabrication
                SET statut_id = pg_temp.ref('statut_fabrication', 'TERMINE'), cout_matieres = ROUND(v_matieres, 2),
                    cout_revient_unitaire = v_revient, cloture_validee_par_id = v_checker, date_cloture = v_jour + TIME '17:00'
                WHERE id = v_ordre;
            END IF;
        END IF;
    END LOOP;
END
$sim$;
