-- =====================================================================
-- Reprise de ventes passees : NAINA-TAMATAVE, pelle noire, novembre 2026
--
-- 50 paquets vendus en 2 livraisons, deja payees et livrees (transport
-- paye par le client : aucun frais) :
--   lot 1 : 20 paquets le 10/11/2026
--   lot 2 : 30 paquets le 24/11/2026
-- Une facture FV par livraison, validee a la date de la livraison, soldee
-- par un paiement MVola du meme jour.
--
-- Fait ce que fait l'application (VenteService.finaliser + PaiementService) :
-- numero FV-2026-xxxx, sortie de stock de l'entrepot principal au CMUP du
-- moment, cout et marge figes, paiement. Le stock DOIT suffire (sinon le
-- script s'arrete sans rien changer) ; si ces pelles ne sont plus dans le
-- stock de l'application, passer c_sortir_stock a FALSE (voir plus bas).
--
-- Execution sur le serveur, depuis ~/harahara (copier d'abord ce fichier) :
--
--   docker compose exec -T db psql -U harahara -d HARAHARA_PROD \
--     -v ON_ERROR_STOP=1 < 03_import_ventes_naina_tamatave.sql
--
-- Tout se fait dans une seule transaction : en cas d'erreur, rien n'est
-- enregistre. Relancable : un lot deja importe (repere par son observation)
-- est ignore.
-- =====================================================================

\set ON_ERROR_STOP on

BEGIN;

DO $import$
DECLARE
    -- ===================== A VERIFIER AVANT DE LANCER =====================
    -- client, tel qu'il est saisi dans l'application (majuscules indifferentes)
    c_client         CONSTANT TEXT    := 'NAINA-TAMATAVE';
    -- reference de l'article (ex. 'ART-0012') ; NULL = recherche par designation
    c_article_ref    CONSTANT TEXT    := NULL;
    c_article_motif  CONSTANT TEXT    := '%pelle%noir%';
    -- prix HT d'UNE piece ; le prix du paquet = prix de la piece x contenance
    c_prix_piece     CONSTANT NUMERIC := 10000;
    -- mode de paiement (ESPECES, MVOLA, ORANGE_MONEY, AIRTEL_MONEY, VIREMENT, CHEQUE)
    -- et reference de transaction (obligatoire sauf en especes)
    -- MVola exige une reference : remplacer par le n° de transaction MVola s'il est connu
    c_mode           CONSTANT TEXT    := 'MVOLA';
    c_reference_lot1 CONSTANT TEXT    := 'Non renseignée (reprise)';
    c_reference_lot2 CONSTANT TEXT    := 'Non renseignée (reprise)';
    -- compte qui apparait comme vendeur et comme saisisseur du paiement
    c_utilisateur    CONSTANT TEXT    := 'admin';
    -- TRUE : les pelles sortent du stock de l'entrepot principal (comme une vraie vente)
    -- FALSE : facture et paiement seulement (pelles deja absentes du stock saisi)
    c_sortir_stock   CONSTANT BOOLEAN := TRUE;
    -- =====================================================================

    v_client       client%ROWTYPE;
    v_article      article%ROWTYPE;
    v_nb           INT;
    v_unite_vente  SMALLINT;
    v_contenance   NUMERIC;
    v_prix_vendu   NUMERIC;
    v_entrepot     BIGINT;
    v_utilisateur  BIGINT;
    v_mode         RECORD;
    v_taux_tva     NUMERIC;
    v_besoin       NUMERIC;
    v_dispo        NUMERIC;
    v_gel          TEXT;
    v_stock        RECORD;
    v_qte_entrepot NUMERIC;
    lot            RECORD;
    v_obs          TEXT;
    v_numero       TEXT;
    v_vente        BIGINT;
    v_ht           NUMERIC;
    v_tva          NUMERIC;
    v_cout         NUMERIC;
BEGIN
    -- ----- Client -----
    SELECT COUNT(*) INTO v_nb FROM client WHERE LOWER(nom) = LOWER(c_client);
    IF v_nb = 0 THEN
        RAISE EXCEPTION 'Client « % » introuvable : creez-le d''abord dans l''application (Clients > Nouveau).', c_client;
    ELSIF v_nb > 1 THEN
        RAISE EXCEPTION 'Plusieurs clients s''appellent « % » : rendez le nom unique.', c_client;
    END IF;
    SELECT * INTO v_client FROM client WHERE LOWER(nom) = LOWER(c_client);

    -- ----- Article -----
    IF c_article_ref IS NOT NULL THEN
        SELECT * INTO v_article FROM article WHERE reference = c_article_ref;
        IF v_article.id IS NULL THEN
            RAISE EXCEPTION 'Article % introuvable.', c_article_ref;
        END IF;
    ELSE
        SELECT COUNT(*) INTO v_nb FROM article WHERE designation ILIKE c_article_motif;
        IF v_nb <> 1 THEN
            RAISE EXCEPTION '% article(s) dont la designation ressemble a « % » : renseignez c_article_ref. Candidats : %',
                v_nb, c_article_motif,
                COALESCE((SELECT string_agg(reference || ' ' || designation, ' ; ') FROM article
                          WHERE designation ILIKE '%pelle%'), 'aucun');
        END IF;
        SELECT * INTO v_article FROM article WHERE designation ILIKE c_article_motif;
    END IF;

    -- Vente au paquet : l'article doit avoir un conditionnement (paquet de N pieces)
    IF v_article.unite_achat_id IS NULL THEN
        RAISE EXCEPTION 'L''article % (%) n''a pas de conditionnement en paquet : impossible de convertir le prix d''une piece en prix du paquet.',
            v_article.reference, v_article.designation;
    END IF;
    v_unite_vente := v_article.unite_achat_id;
    v_contenance  := v_article.quantite_par_unite_achat;
    v_prix_vendu  := c_prix_piece * v_contenance;

    -- ----- Contexte -----
    SELECT id INTO v_entrepot FROM entrepot WHERE principal;
    SELECT id INTO v_utilisateur FROM utilisateur WHERE username = c_utilisateur;
    IF v_utilisateur IS NULL THEN
        RAISE EXCEPTION 'Utilisateur % introuvable.', c_utilisateur;
    END IF;
    SELECT id, reference_obligatoire INTO v_mode FROM mode_paiement WHERE code = c_mode;
    IF v_mode.id IS NULL THEN
        RAISE EXCEPTION 'Mode de paiement % inconnu.', c_mode;
    END IF;
    IF v_mode.reference_obligatoire AND (c_reference_lot1 IS NULL OR c_reference_lot2 IS NULL) THEN
        RAISE EXCEPTION 'Le mode % exige une reference de transaction pour chaque lot.', c_mode;
    END IF;
    SELECT taux_tva INTO v_taux_tva FROM parametre WHERE id = 1;

    -- ----- Stock : verrou, disponible dans l'entrepot principal, pas d'inventaire en cours -----
    IF c_sortir_stock THEN
        SELECT SUM(l.quantite) * v_contenance INTO v_besoin
        FROM (VALUES (20), (30)) AS l (quantite);
        -- les lots deja importes ne comptent plus
        v_besoin := v_besoin - COALESCE((SELECT SUM(lv.quantite * lv.quantite_par_unite) FROM ligne_vente lv
                                         JOIN vente v ON v.id = lv.vente_id
                                         WHERE v.observations LIKE 'Reprise NAINA-TAMATAVE 11/2026 %'), 0);
        PERFORM 1 FROM stock WHERE article_id = v_article.id FOR UPDATE;
        SELECT quantite INTO v_dispo FROM stock_entrepot
        WHERE article_id = v_article.id AND entrepot_id = v_entrepot;
        IF v_besoin > COALESCE(v_dispo, 0) THEN
            RAISE EXCEPTION 'Stock insuffisant pour % dans l''entrepot principal : % disponible(s), % necessaire(s). Rien n''a ete enregistre (voir c_sortir_stock).',
                v_article.designation, COALESCE(v_dispo, 0), v_besoin;
        END IF;
        SELECT string_agg(i.numero, ', ') INTO v_gel
        FROM ligne_inventaire li JOIN inventaire i ON i.id = li.inventaire_id
        JOIN statut_inventaire s ON s.id = i.statut_id
        WHERE li.article_id = v_article.id AND i.entrepot_id = v_entrepot AND s.code IN ('EN_COMPTAGE', 'A_VALIDER');
        IF v_gel IS NOT NULL THEN
            RAISE EXCEPTION 'L''article est gele par l''inventaire % : terminez-le avant l''import.', v_gel;
        END IF;
    END IF;

    -- ----- Une facture par livraison -----
    FOR lot IN SELECT * FROM (VALUES
                   (1, DATE '2026-11-10', 20, c_reference_lot1),
                   (2, DATE '2026-11-24', 30, c_reference_lot2)
               ) AS x (numero_lot, date_lot, paquets, reference) ORDER BY numero_lot
    LOOP
        v_obs := format('Reprise NAINA-TAMATAVE 11/2026 lot %s/2 : %s paquets de %s, livrés le %s (transport payé par le client)',
                        lot.numero_lot, lot.paquets, v_article.designation, to_char(lot.date_lot, 'DD/MM/YYYY'));
        IF EXISTS (SELECT 1 FROM vente WHERE observations LIKE format('Reprise NAINA-TAMATAVE 11/2026 lot %s/2 %%', lot.numero_lot)) THEN
            RAISE NOTICE 'Lot % deja importe : ignore.', lot.numero_lot;
            CONTINUE;
        END IF;

        -- Numero de facture (meme compteur que NumerotationService, annee de la vente)
        INSERT INTO numerotation (prefixe, annee, dernier)
        VALUES ('FV', EXTRACT(YEAR FROM lot.date_lot)::INT, 1)
        ON CONFLICT (prefixe, annee) DO UPDATE SET dernier = numerotation.dernier + 1
        RETURNING 'FV-' || annee || '-' || LPAD(dernier::TEXT, 4, '0') INTO v_numero;

        v_ht  := lot.paquets * v_prix_vendu;
        v_tva := ROUND(v_ht * v_taux_tva / 100);

        INSERT INTO vente (numero, client_id, entrepot_id, date_vente, statut_id, taux_tva,
                           total_brut_ht, total_remise, total_ht, total_tva, total_ttc,
                           observations, vendeur_id, date_creation, date_validation)
        VALUES (v_numero, v_client.id, v_entrepot, lot.date_lot,
                (SELECT id FROM statut_vente WHERE code = 'VALIDEE'), v_taux_tva,
                v_ht, 0, v_ht, v_tva, v_ht + v_tva,
                v_obs, v_utilisateur, lot.date_lot, lot.date_lot)
        RETURNING id INTO v_vente;

        -- Ligne au paquet : sortie en pieces (paquets x contenance) au CMUP du moment
        SELECT quantite, cmup INTO v_stock FROM stock WHERE article_id = v_article.id;
        INSERT INTO ligne_vente (vente_id, article_id, unite_vente_id, quantite_par_unite, quantite,
                                 prix_catalogue_ht, remise_pct, prix_unitaire_ht, montant_ht, cout_unitaire)
        VALUES (v_vente, v_article.id, v_unite_vente, v_contenance, lot.paquets,
                v_prix_vendu, 0, v_prix_vendu, v_ht, COALESCE(v_stock.cmup, 0));

        IF c_sortir_stock THEN
            UPDATE stock SET quantite = quantite - lot.paquets * v_contenance, date_maj = CURRENT_TIMESTAMP
            WHERE article_id = v_article.id
            RETURNING quantite, cmup INTO v_stock;
            UPDATE stock_entrepot SET quantite = quantite - lot.paquets * v_contenance, date_maj = CURRENT_TIMESTAMP
            WHERE article_id = v_article.id AND entrepot_id = v_entrepot
            RETURNING quantite INTO v_qte_entrepot;
            INSERT INTO mouvement_stock (article_id, entrepot_id, quantite_apres_entrepot, type_mouvement_id, quantite,
                                         cout_unitaire, quantite_apres, cmup_apres, reference, vente_id, utilisateur_id)
            VALUES (v_article.id, v_entrepot, v_qte_entrepot,
                    (SELECT id FROM type_mouvement WHERE code = 'SORTIE_VENTE'),
                    lot.paquets * v_contenance, v_stock.cmup, v_stock.quantite, v_stock.cmup,
                    v_numero, v_vente, v_utilisateur);
        END IF;

        v_cout := ROUND(COALESCE(v_stock.cmup, 0) * lot.paquets * v_contenance);
        UPDATE vente SET cout_total = v_cout, marge_totale = total_ht - v_cout WHERE id = v_vente;

        -- Paiement integral le jour de la livraison
        INSERT INTO paiement (vente_id, date_paiement, montant, mode_paiement_id, reference, saisi_par_id, date_saisie)
        VALUES (v_vente, lot.date_lot, v_ht + v_tva, v_mode.id, lot.reference, v_utilisateur, lot.date_lot);
        UPDATE vente SET montant_paye = montant_paye + v_ht + v_tva WHERE id = v_vente;

        RAISE NOTICE 'Lot % : facture % du %, % paquets x % Ar = % Ar TTC, payee (%).',
            lot.numero_lot, v_numero, to_char(lot.date_lot, 'DD/MM/YYYY'), lot.paquets,
            to_char(v_prix_vendu, 'FM999G999G999'), to_char(v_ht + v_tva, 'FM999G999G999'), c_mode;
    END LOOP;
END
$import$;

-- Controle : les factures importees
SELECT v.numero, v.date_vente, c.nom AS client, lv.quantite AS paquets, lv.prix_unitaire_ht AS prix_paquet,
       v.total_ttc, v.montant_paye, v.marge_totale
FROM vente v
JOIN client c       ON c.id = v.client_id
JOIN ligne_vente lv ON lv.vente_id = v.id
WHERE v.observations LIKE 'Reprise NAINA-TAMATAVE 11/2026 %'
ORDER BY v.date_vente;

COMMIT;
