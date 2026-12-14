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
- Migrations en place : `V1` authentification (utilisateurs, rôles), `V2` paramètres généraux, `V3` listes métier (unité, mode de paiement, motif d'écart), `V4` articles (`numerotation`, unité `PAQUET`, `type_article`, `article`), `V5` achats (`fournisseur`, `statut_commande`, `commande_achat`, `ligne_commande_achat`). Tables système déclarées dans `ReferentielSystemeService.TABLES` : `type_article`, `statut_commande`.
- Données de dev : 4 fournisseurs locaux (dont 1 inactif), 7 articles `ART-0001`… (lame ressort, manche, bêche, clous et rivets par paquet, 1 inactif), 4 bons de commande `CA-2026-0001`… (brouillon, commandée en retard, commandée, annulée).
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
- **Fabrication** : une **nomenclature** (recette) par produit fini donne les quantités de matières pour une unité (ex. 1 bêche = 2 kg de lame ressort). Un **ordre de fabrication** suit le cycle : matières remises à l'ouvrier (sortie de stock), puis produits finis rendus (entrée de stock), avec écart matière constaté à la clôture. Le coût de revient du produit fini = coût CMUP des matières réellement consommées (+ main d'œuvre si elle est saisie) ; il alimente le CMUP du produit fini. Les mouvements de fabrication passent par `StockService` comme les autres.
- **Numérotation** : `NumerotationService.prochainNumero(prefixe, date)` (CA, BR, OF, FV, AV, INV… → `FV-2026-0001`), également `MANDATORY` ; le numéro de facture n'est attribué qu'à la validation.
- **TVA** : paramètre global (`ParametreService`) ; `NavigationAdvice` expose `tvaApplicable`, `ht`, `ttc` à toutes les vues, ainsi que les pastilles « à valider » du sidebar et `lienPagination`.
- **Paiements** : même système que Tantana (modes de paiement, paiements partiels, avoirs).
- **Erreurs** : les services lèvent `RegleMetierException` (champ optionnel), `DoublonException`, `ElementIntrouvableException` ; chaque contrôleur les attrape lui-même (pas de `@ControllerAdvice` d'erreur) et les convertit en `erreurs.rejectValue(...)` ou en flash `erreur` / `succes`.

### Sécurité
`SecurityConfig` : accès par préfixe d'URL et par rôle (ADMIN, ACHETEUR, VENDEUR, GESTIONNAIRE_STOCK, MAKER, CHECKER — plus un rôle dédié à la fabrication si besoin ; utilisateur ↔ rôles en ManyToMany), complété par `@PreAuthorize` sur les services. `ChangementMotDePasseInterceptor` force le changement du mot de passe temporaire à la connexion (l'ADMIN ne choisit jamais le mot de passe). Utilisateurs désactivés, jamais supprimés.

### Vues (Thymeleaf)
- `layout.html` (thymeleaf-layout-dialect) + `fragments/commun.html` (`alertes`, `filtres`, `pagination`, `periode`, `badgeStatut`, `boutonStatut`).
- Nommage : les vues d'un **document** sont préfixées par son code : `templates/commandes/bc-liste.html`, `bc-saisie.html`, `bc-fiche.html` (bon de commande) ; même règle pour les suivants (`br-` réception, `of-` ordre de fabrication, `fv-` facture…). Les référentiels gardent le nom de l'entité : `articles/article-liste`, `fournisseurs/fournisseur-saisie`. JS propre à un écran : `static/js/<vue>.js` (ex. `bc-saisie.js`).
- Assets en webjars locaux (Bootstrap 5.3, Bootstrap Icons, Tom Select, Chart.js 4.4, Inter) — aucun CDN. Couleurs uniquement via les variables `--tt-*` de `static/css/app.css` (mode clair / sombre, `theme.js`).
- Confirmations : jamais `confirm()` / `alert()`. Utiliser le modal commun via `data-confirmation`, `data-confirmation-titre`, `data-confirmation-bouton`, `data-confirmation-style` sur le `<form>` (`confirmation.js`, chargé avant `loader.js`). `loader.js` ajoute automatiquement un indicateur sur les boutons d'envoi et `a.btn` ; exclure avec `data-sans-loader`.
- Exports : PDF via OpenPDF (`FactureService`), Excel via Apache POI.
