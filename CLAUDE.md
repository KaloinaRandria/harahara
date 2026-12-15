# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Harahara : application de gestion commerciale **avec fabrication** (achats locaux, réceptions, stock, fabrication, ventes, inventaires) pour une PME malgache. Spring Boot 4.2 / Java 17, rendu serveur Thymeleaf, PostgreSQL + Flyway, packagée en `war`. Le code, les commentaires, les messages et l'UI sont **en français** (identifiants sans accents) — garder cette convention.

Harahara reprend l'architecture et les conventions de **Tantana** (`../../Tantana/tantana`), qui sert de référence : avant d'écrire un module, regarder son équivalent dans Tantana et en reprendre la structure. Différences métier :

| | Tantana | Harahara |
|---|---|---|
| Approvisionnement | import (fournisseurs étrangers, devises, transitaires) | **local uniquement** : fournisseurs malgaches, tout en Ariary |
| Coût d'achat | achat × taux + frais transitaire répartis (`RepartitionFrais`) | prix d'achat local (pas de devise, pas de transitaire, pas de frais d'approche) |
| Stock | articles achetés et revendus | **matières premières** + **produits finis** issus de la fabrication |
| Paiements | modes de paiement, avoirs | identique à Tantana |

Ne pas recopier depuis Tantana : `Devise`, `Transitaire`, `TypeFrais`, `FraisReception`, `RepartitionFrais`, les taux de change et le double CMUP achat / revient lié à l'import.

## Commandes

```bash
./mvnw spring-boot:run                          # profil dev par défaut -> http://localhost:8080/harahara
./mvnw -DskipTests package                      # construit target/harahara.war (sans secrets ni donnees dev)
./mvnw test                                     # tests (contextLoads : nécessite PostgreSQL)
./mvnw test -Dtest=HaraharaApplicationTests     # un seul test (ajouter #methode pour une méthode)
```

Lancement pour vérification (configurations de `.claude/launch.json`, à démarrer avec `preview_start`) :
- `harahara-dev` : profil `dev`, port 8084, base `HARAHARA_DEV`.
- `harahara-uat` : profils `dev,uat`, port 8085, base `HARAHARA_UAT`.

Pas de linter configuré. La seule suite de tests est `HaraharaApplicationTests` (chargement du contexte).

## Configuration et profils

- `application.properties` : context-path `/harahara`, `ddl-auto=validate` (le schéma est **uniquement** géré par Flyway), `open-in-view=false`, import optionnel de `application-secret.properties` (hors git ; modèle : `application-secret.properties.example`). Les variables d'environnement `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` priment.
- `dev` (`application-dev.properties`, hors git) : base `HARAHARA_DEV`, Flyway charge `db/migration` + `db/dev`.
- `uat` : base `HARAHARA_UAT`, Flyway charge `db/migration` + `db/dev` ; combiner avec `dev` (`dev,uat`) pour garder logs et rechargement.
- `prod` : tout vient de l'environnement, `flyway.clean-disabled`, cache Thymeleaf.

## Déploiement (Docker uniquement)

Pile `docker-compose.preprod.yml` (`db`, `app`, `sauvegarde`), base `HARAHARA_PREPROD`, app sur `http://localhost:8091/harahara`, PostgreSQL exposé sur `127.0.0.1:5434` (ports distincts de Tantana : 8090 / 5433, pour faire tourner les deux). Le service `sauvegarde` exécute `docker/sauvegarde/sauvegarder.sh` : `pg_dump` chaque vendredi à 20 h dans `docker-data/backups`, 12 semaines conservées, rattrapage au démarrage. Garder la même version de PostgreSQL pour `db` et `sauvegarde`. Guide détaillé : celui de Tantana (`deploy/DEPLOIEMENT_DOCKER_PREPROD.md`) en remplaçant noms et ports.

## Base de données (Flyway)

- `db/migration/V<n>__*.sql` : migrations versionnées. Toute modification de schéma = nouvelle migration `V<n+1>` ; ne jamais éditer une migration déjà appliquée.
- Migrations en place : `V1` authentification (utilisateurs, rôles), `V2` paramètres généraux, `V3` listes métier (unité, mode de paiement, motif d'écart), `V4` articles (`numerotation`, unité `PAQUET`, `type_article`, `article`), `V5` achats (`fournisseur`, `statut_commande`, `commande_achat`, `ligne_commande_achat`), `V6` stock (`type_mouvement`, `stock`, `mouvement_stock`), `V7` prix de vente (`article.prix_vente_ht`, `prix_vente_conditionnement_ht`, `historique_prix_vente`), `V8` clients (`type_client`, `client`, client comptoir unique), `V9` ventes (`statut_vente`, `vente`, `ligne_vente`, `mouvement_stock.vente_id`), `V10` paiements et avoirs (`statut_paiement`, `paiement`, `avoir`, `ligne_avoir`, cumuls `vente.montant_paye` / `montant_avoirs`, `ligne_vente.quantite_avoir`, `mouvement_stock.avoir_id`), `V11` réceptions (`statut_reception`, `reception`, `ligne_reception`, type de mouvement `ENTREE_ACHAT`, `mouvement_stock.reception_id`), `V12` fabrication (`statut_fabrication`, `ouvrier`, `nomenclature`, `ligne_nomenclature`, `ordre_fabrication`, `ligne_ordre_fabrication`, types de mouvement `SORTIE_FABRICATION` / `RETOUR_MATIERE` / `ENTREE_FABRICATION`, motifs d'écart `CHUTE_MATIERE` / `ECONOMIE_MATIERE`, `mouvement_stock.ordre_fabrication_id`). Tables système déclarées dans `ReferentielSystemeService.TABLES` : `type_article`, `statut_commande`, `statut_reception`, `type_mouvement`, `type_client`, `statut_vente`, `statut_paiement`, `statut_fabrication`.
- Données de dev : 4 fournisseurs locaux (dont 1 inactif), 7 articles `ART-0001`… (lame ressort, manche, bêche, clous et rivets par paquet, 1 inactif), 4 bons de commande `CA-2026-0001`… (brouillon, commandée en retard, commandée, annulée), un 8e article `ART-0008` râteau (produit fini), stock initial (mouvements `STOCK_INITIAL`), prix de vente sur les articles vendables, 4 clients (2 professionnels, 1 particulier, 1 inactif) et 4 ventes : `DEV-1` brouillon du `vendeur`, `DEV-2` à contrôler saisie par `maker` (clous au paquet et à la pièce), `DEV-3` facturée à crédit (clous au paquet et à la pièce, paiement partiel MVola, avoir d'une bêche avec retour en stock), `DEV-4` facturée et payée en espèces. DEV-3 et DEV-4 sont facturées par un bloc `DO` qui reproduit `VenteService.finaliser` (numéro FV, sortie de stock) et `AvoirService.creer`. Trois commandes avec réception, repérées par leur observation : `DEV-R1` validée en partie (clous et rivets au paquet, 1 paquet refusé), `DEV-R2` à valider saisie par `maker`, `DEV-R3` rejetée par `checker`. Fabrication : 3 ouvriers (1 inactif), nomenclatures bêche et râteau, 5 ordres repérés par leur observation : `DEV-F1` brouillon, `DEV-F2` remise à valider, `DEV-F3` en cours, `DEV-F4` clôture à valider (1 pièce ratée), `DEV-F5` terminé avec 1 kg de lame en trop ; saisis par `maker`, contrôlés par `checker` (qui ont aussi GESTIONNAIRE_STOCK), mouvements créés par `pg_temp.mouvement_of` qui reproduit `StockService`.
- `db/dev/R__donnees_test.sql` : comptes de test (admin, stock, vendeur, acheteur, polyvalent, maker, checker, inactif), mot de passe commun indiqué en tête du script. Les scripts dev résolvent les identifiants de référentiel avec `pg_temp.ref('table', 'CODE')` (même fonction que Tantana).
- Quand un module référence une liste métier, ajouter sa requête `compterUtilisations` dans le repository et la brancher dans `ReferentielService.utilisations`.
- Premier ADMIN en préprod : `deploy/sql/02_creer_admin.sql`.

## Architecture

Packages par couche sous `mg.working.harahara` : `entity` (+ `entity/conversion`), `repository`, `service`, `controller`, `dto`, `exception`, `securite`. Toute nouvelle classe va dans le package de sa couche.

### Référentiels : jamais d'enum en texte
- **Valeurs système** (statuts, types qui pilotent le code) : enum Java implémentant `ValeurSysteme` avec un id `short` figé, stocké en colonne `SMALLINT` via un `Convertisseur*` (`@Converter(autoApply = true)`, base `ConvertisseurValeurSysteme`). Libellé / couleur / description viennent des tables `statut_*` / `type_*`, mis en cache dans `LibellesSysteme` (chargé par `ReferentielSystemeService`). Ne jamais utiliser `@Enumerated(STRING)`. Nouvelle valeur système = enum + convertisseur + table de référence + onglet.
- **Listes métier modifiables** (unité, mode de paiement, motif d'écart…) : entités héritant de `ReferentielModifiable` (code figé, libellé unique, désactivation plutôt que suppression). Les comportements passent par des drapeaux en base (`reference_obligatoire`…), jamais par un test sur un code (`'ESPECES'`).
- Écran unique : `/admin/referentiels?onglet=...` (`ReferentielController`).
- `@EntityGraph` en `EntityGraphType.LOAD`, sinon les associations EAGER deviennent des proxys et lèvent `LazyInitializationException` dans les vues (open-in-view est désactivé).

### Règles métier transverses
- **Maker / checker** : réceptions, ventes hors plafond, inventaires et fabrications passent par un statut `A_VALIDER` ; le validateur doit être une autre personne que le saisisseur. Le stock ne bouge qu'à la validation.
- **Stock** : toutes les entrées/sorties passent par `StockService` (méthodes en `Propagation.MANDATORY`, appelées depuis la transaction du document) qui crée un `MouvementStock`. Valorisation en Ariary (MGA) au CMUP. Les articles d'un inventaire ouvert sont gelés.
- **Articles** : un article est une **matière première** (achetée, consommée par la fabrication, ex. lame ressort en kg), un **produit fini** (fabriqué, vendu, ex. bêche) ou un article de négoce (acheté et revendu tel quel). Le type est une valeur système (`TypeArticle`), pas un texte. Un produit fini n'est jamais commandé ni conditionné (`TypeArticle.isAchetable()`).
- **Conditionnement d'achat** : l'unité de l'article (`unite_id`) est l'unité de stock **et** de vente. Un article peut s'acheter **obligatoirement** par paquet (`unite_achat_id` + `quantite_par_unite_achat`, ex. paquet de 100 pièces ; les deux ensemble ou aucun, unité d'achat ≠ unité de stock). La commande se fait alors en nombre **entier** de paquets, au prix du paquet. La ligne de commande fige `unite_commande_id` et `quantite_par_unite` : à la réception, quantité en stock = quantité × contenance et coût unitaire de stock = prix ÷ contenance (CMUP tenu à l'unité de stock).
- **Commandes d'achat** : pas de maker / checker (le double contrôle se fait à la réception). Cycle `BROUILLON → COMMANDEE → PARTIELLEMENT_RECUE → RECUE`, `CLOTUREE`, `ANNULEE` (tant que rien n'est reçu). Montants en Ariary HT ; la fiche affiche TVA et TTC si le taux global > 0.
- **Réceptions (BR)** : `/achats/receptions`, vues `br-liste`, `br-saisie`, `br-fiche` ; saisie depuis le bon de commande par un MAKER, cycle `A_VALIDER → VALIDEE` ou `REJETEE` (motif obligatoire, l'auteur corrige et la réception repart en `A_VALIDER`). Saisie dans l'unité de la commande (paquets entiers), reçu ≤ reste à recevoir ; la quantité refusée (paquet abîmé ou incomplet, refusé en entier) est tracée, n'entre pas en stock et reste à recevoir. Une seule réception en attente par commande. À la validation : `StockService.entrerAchat` avec quantité × contenance et prix ÷ contenance, puis statut de la commande (inchangé si tout est refusé). Le prix est toujours celui de la commande. Toute écriture verrouille d'abord la commande (`CommandeAchatRepository.findPourMiseAJour`). Commande non modifiable dès qu'une réception existe, ni annulable ni clôturable tant qu'une réception est en attente ; une réception validée n'est plus modifiable.
- **Ventes (factures FV)** : cycle `BROUILLON → A_VALIDER → VALIDEE` ; seuls les articles vendables (`TypeArticle.isVendable()` : pas les matières premières, prix de vente renseigné) sont proposés. Un article conditionné se vend à la pièce **ou** au paquet, ligne par ligne (paquet en nombre entier, prix du paquet = `prix_vente_conditionnement_ht` ou à défaut prix unitaire × contenance). La ligne fige unité vendue, contenance, prix catalogue, remise et coût CMUP. Passage en `A_VALIDER` si remise > plafond vendeur (`parametre.remise_max_vendeur`) ou prix net par unité de stock < CMUP ; approbation / refus par un CHECKER (ou ADMIN) autre que le vendeur, le refus renvoie en brouillon. Le numéro `FV-` est attribué et le stock sort (`StockService.sortirVente`) à la validation ; une facture validée n'est plus modifiable. PDF par `FactureService`. Contrôle aussi si le client à crédit (plafond > 0) dépasse son plafond : encours (reste à payer de ses factures) + cette vente. Livraison différée : module suivant.
- **Paiements** : plusieurs par facture, mode issu du référentiel `mode_paiement` (référence exigée si `reference_obligatoire`), montant ≤ reste à payer, facture verrouillée (`VenteRepository.findPourMiseAJour`). Jamais supprimés : l'ADMIN annule avec un motif, le paiement reste visible barré. Statut de paiement calculé (`StatutPaiement`, jamais stocké) : reste à payer = TTC − avoirs − paiements ; trop-perçu signalé après un avoir.
- **Avoirs (AV)** : seule correction d'une facture validée, par un CHECKER ou l'ADMIN (`av-saisie`, `av-fiche`). Quantité créditée dans l'unité de la ligne (paquets entiers), au prix net facturé ; retour en stock au choix, en unités de stock au CMUP figé sur la facture (`StockService.retourVente`). L'avoir fige son coût pour corriger la marge ; le dernier avoir qui solde la facture absorbe les écarts d'arrondi.
- **Prix de vente** : fixés par l'ADMIN seul sur la fiche article (un non-admin ne peut pas les modifier, même en forgeant la requête) ; chaque changement est tracé dans `historique_prix_vente` avec le CMUP du moment et un motif.
- **Nomenclatures** : une seule par produit fini, quantités de matières pour **une** unité (ex. 1 bêche = 2 kg de lame ressort) ; matière = matière première ou négoce (`TypeArticle.isConsommable()`), jamais un produit fini. Gérées par ADMIN et GESTIONNAIRE_STOCK. La recette est recopiée sur l'ordre à sa création : la modifier ne change pas les ordres existants, et le produit d'un ordre ne change plus. Type et unité d'un article figés dès qu'il figure dans une nomenclature ou un ordre.
- **Ordres de fabrication (OF)** : `/fabrication/ordres`, vues `of-liste`, `of-saisie`, `of-cloture`, `of-fiche`. Cycle `BROUILLON → REMISE_A_VALIDER → EN_COURS → CLOTURE_A_VALIDER → TERMINE`, `ANNULE` (avant la remise seulement). **Deux contrôles** par un CHECKER autre que le saisisseur : la remise (sortie des matières, `StockService.sortirFabrication`, CMUP figé sur la ligne) et la clôture (`retourMatiere` au CMUP figé, puis `entrerFabrication` au coût de revient). Refus avec motif : retour en brouillon ou en cours. Le contrôleur valide la `version` affichée ; modifier un ordre à valider le remet dans le circuit. Quantité remise ajustable au départ ; pas de complément de matière en cours d'ordre ni de retour en plusieurs fois (une seule clôture). Ouvriers : simple liste, sans compte.
- **Écart et coût de revient** : écart = (remise − rendue) − recette × (bonnes **+ ratées**) ; tout écart ≠ 0 exige un motif (`motif_ecart`). Coût de revient unitaire = (matières consommées au CMUP figé + main d'œuvre globale facultative) ÷ pièces **bonnes** ; il alimente le CMUP du produit fini. Les pièces ratées n'entrent pas en stock. Aucune pièce bonne : pas d'entrée, la perte est affichée. Pour arrêter un ordre en cours : clôture à 0 pièce avec toutes les matières rendues.
- **Numérotation** : `NumerotationService.prochainNumero(prefixe, date)` (CA, BR, OF, FV, AV, INV… → `FV-2026-0001`), également `MANDATORY` ; le numéro de facture n'est attribué qu'à la validation.
- **TVA** : paramètre global (`ParametreService`) ; `NavigationAdvice` expose `tvaApplicable`, `ht`, `ttc` à toutes les vues, ainsi que les pastilles « à valider » du sidebar et `lienPagination`.
- **Paiements** : même système que Tantana (modes de paiement, paiements partiels, avoirs).
- **Erreurs** : les services lèvent `RegleMetierException` (champ optionnel), `DoublonException`, `ElementIntrouvableException` ; chaque contrôleur les attrape lui-même (pas de `@ControllerAdvice` d'erreur) et les convertit en `erreurs.rejectValue(...)` ou en flash `erreur` / `succes`.

### Sécurité
`SecurityConfig` : accès par préfixe d'URL et par rôle (ADMIN, ACHETEUR, VENDEUR, GESTIONNAIRE_STOCK, MAKER, CHECKER ; la fabrication est ouverte à ADMIN et GESTIONNAIRE_STOCK, avec MAKER pour saisir et CHECKER pour contrôler ; utilisateur ↔ rôles en ManyToMany), complété par `@PreAuthorize` sur les services. `ChangementMotDePasseInterceptor` force le changement du mot de passe temporaire à la connexion (l'ADMIN ne choisit jamais le mot de passe). Utilisateurs désactivés, jamais supprimés.

### Vues (Thymeleaf)
- `layout.html` (thymeleaf-layout-dialect) + `fragments/commun.html` (`alertes`, `filtres`, `pagination`, `periode`, `badgeStatut`, `boutonStatut`).
- Nommage : les vues d'un **document** sont préfixées par son code : `templates/commandes/bc-liste.html`, `bc-saisie.html`, `bc-fiche.html` (bon de commande) ; même règle pour les suivants (`br-` réception, `of-` ordre de fabrication, `fv-` facture…). Les référentiels gardent le nom de l'entité : `articles/article-liste`, `fournisseurs/fournisseur-saisie`. JS propre à un écran : `static/js/<vue>.js` (ex. `bc-saisie.js`).
- Assets en webjars locaux (Bootstrap 5.3, Bootstrap Icons, Tom Select, Chart.js 4.4, Inter) — aucun CDN. Couleurs uniquement via les variables `--tt-*` de `static/css/app.css` (mode clair / sombre, `theme.js`).
- Confirmations : jamais `confirm()` / `alert()`. Utiliser le modal commun via `data-confirmation`, `data-confirmation-titre`, `data-confirmation-bouton`, `data-confirmation-style` sur le `<form>` (`confirmation.js`, chargé avant `loader.js`). `loader.js` ajoute automatiquement un indicateur sur les boutons d'envoi et `a.btn` ; exclure avec `data-sans-loader`.
- Exports : PDF via OpenPDF (`FactureService`), Excel via Apache POI.
