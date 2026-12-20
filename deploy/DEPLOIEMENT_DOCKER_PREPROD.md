# Déploiement de Harahara en préproduction (Docker, en local)

La préprod fait tourner **le même war et le même profil Spring que la production** (`prod`), avec une base séparée (`HARAHARA_PREPROD`), des ports distincts et un accès HTTP simple. Elle peut tourner en même temps que la préprod de Tantana (8090 / 5433).

> Docker est le seul mode de déploiement de Harahara.

---

## 0. Vue d'ensemble

```
 Navigateur ──► http://localhost:8091/harahara
                     │
          ┌──────────▼──────────┐        ┌──────────────────────────┐
          │ harahara-preprod-app│  JDBC  │ harahara-preprod-db      │
          │ eclipse-temurin 17  ├───────►│ postgres:16              │
          │ war décompressé     │        │ base HARAHARA_PREPROD    │
          └──────────┬──────────┘        └────────────┬─────────────┘
                     │                                │
               ./docker-data/logs          volume harahara_preprod_pgdata
                                                      ▲
                              harahara-preprod-sauvegarde (pg_dump)
                              ──► ./docker-data/backups
```

| Élément | Valeur |
|---|---|
| Profil Spring | `prod` |
| URL | `http://localhost:8091/harahara` |
| Base | `HARAHARA_PREPROD`, utilisateur `harahara` |
| PostgreSQL depuis le poste | `127.0.0.1:5434` |
| Sauvegarde | chaque vendredi à 20 h dans `docker-data/backups/`, 12 semaines conservées |
| Schéma | créé par **Flyway** au premier démarrage (`db/migration` uniquement : ni données de dev, ni simulation, ni comptes de test) |
| Secrets | `.env` à la racine (hors git) |

Fichiers utilisés, tous déjà présents dans le dépôt :

```
harahara/
├── .dockerignore
├── .env                                  (hors git, à créer : §2)
├── Dockerfile                            (build Maven multi-étapes, JRE 17, utilisateur non root)
├── docker-compose.preprod.yml            (services db, app, sauvegarde)
├── docker/preprod/initdb/01_extensions.sql   (pgcrypto, exécuté à la création du volume)
├── docker/sauvegarde/sauvegarder.sh
└── deploy/sql/02_creer_admin.sql         (premier compte ADMIN)
```

---

## 1. Prérequis

| Outil | Vérification |
|---|---|
| Docker Desktop démarré | `docker version` |
| Docker Compose v2 | `docker compose version` |
| Ports 8091 et 5434 libres | `lsof -iTCP:8091 -sTCP:LISTEN` (aucune ligne) |
| Dépôt à jour et commité | `git status` |

Java et Maven ne sont **pas** nécessaires : le war est compilé dans le conteneur.

Toutes les commandes se lancent depuis la racine du projet :

```bash
cd ~/Documents/WORKING-DIR/ERP-PROJECT/HaraHara/harahara
```

Marquer la version déployée (recommandé) :

```bash
git tag preprod-$(date +%Y%m%d-%H%M)
```

---

## 2. Créer le fichier `.env` (une seule fois)

```bash
[ -e .env ] && echo ".env existe deja : ne pas le remplacer" || { printf 'POSTGRES_PASSWORD=%s\n' "$(openssl rand -hex 24)" > .env && chmod 600 .env; }
```

Réglages facultatifs, à ajouter dans `.env` :

| Variable | Défaut | Rôle |
|---|---|---|
| `SAUVEGARDE_JOUR` | `5` | 1 = lundi … 7 = dimanche |
| `SAUVEGARDE_HEURE` | `20:00` | format `HH:MM` |
| `SAUVEGARDE_RETENTION` | `12` | semaines conservées |
| `SAUVEGARDE_COPIE_DIR` | vide | second emplacement (§8.3) |

> ⚠ `POSTGRES_PASSWORD` n'est appliqué **qu'à la création du volume**. Ne plus le modifier ensuite, sinon l'application ne peut plus se connecter. Garder une copie de `.env` en lieu sûr.

Vérifier :

```bash
git check-ignore .env && docker compose -f docker-compose.preprod.yml config --quiet
```

Attendu : `.env` affiché, puis aucune erreur.

---

## 3. Construire et démarrer

```bash
docker compose -f docker-compose.preprod.yml up -d --build
```

Le premier build prend plusieurs minutes (téléchargement des dépendances Maven, mis en cache ensuite). Ordre de démarrage : `db` (puis `01_extensions.sql` à la création du volume) → `app` dès que la base est `healthy` (Flyway crée le schéma V1 → V15) → `sauvegarde`.

Suivre le démarrage :

```bash
docker compose -f docker-compose.preprod.yml logs -f app
```

Attendre `Started HaraharaApplication in … seconds`, puis quitter avec `Ctrl+C` (le conteneur continue). Le profil prod journalise en `WARN` : Flyway et Tomcat restent silencieux. Pour voir les migrations appliquées :

```bash
docker compose -f docker-compose.preprod.yml exec -T db psql -U harahara -d HARAHARA_PREPROD -c "select version, description, success from flyway_schema_history order by installed_rank"
```

Vérifier l'état :

```bash
docker compose -f docker-compose.preprod.yml ps
```

```bash
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8091/harahara/login
```

Attendu : `db` et `sauvegarde` en `healthy` (la sauvegarde peut mettre ~2 min), `app` en `running`, et `200`.

---

## 4. Créer le premier compte ADMIN

À faire **après** le §3 (les tables doivent exister). Remplacer le mot de passe provisoire et l'email :

```bash
docker compose -f docker-compose.preprod.yml exec -T db psql -U harahara -d HARAHARA_PREPROD -v mdp="Harahara@2026" -v email="admin@entreprise.mg" < deploy/sql/02_creer_admin.sql
```

Attendu en fin de sortie : `admin | t | t | ADMIN`. Sans effet si le compte `admin` existe déjà (l'email se modifie alors depuis l'écran Utilisateurs).

Puis :
1. Ouvrir `http://localhost:8091/harahara`, se connecter avec `admin` et le mot de passe provisoire : son changement est imposé.
2. Régler les paramètres (société, TVA, remise maximale vendeur) et les référentiels (`/admin/referentiels`).
3. Créer les utilisateurs, dont au moins un **MAKER** et un **CHECKER distincts** (avec GESTIONNAIRE_STOCK pour la fabrication), afin de tester les circuits de validation.

**Depuis un autre poste du réseau** : `http://<IP-du-Mac>:8091/harahara`. Cela fonctionne en HTTP grâce à `SERVER_SERVLET_SESSION_COOKIE_SECURE=false` dans le compose ; le pare-feu macOS peut demander d'autoriser Docker.

---

## 5. Recette (après chaque déploiement)

- [ ] Connexion `admin`, changement de mot de passe forcé ; création puis désactivation d'un utilisateur.
- [ ] Référentiels : ajout / désactivation d'une unité, d'un mode de paiement.
- [ ] Entrepôts : un seul principal ; création d'un second entrepôt.
- [ ] Achat : bon de commande → réception saisie par le MAKER, validation refusée au saisisseur, acceptée par le CHECKER ; le stock n'entre qu'à la validation.
- [ ] Fabrication : nomenclature, ordre (remise puis clôture validées par le CHECKER), CMUP du produit fini.
- [ ] Vente : numéro `FV-` attribué à la validation, PDF de la facture, paiement, avoir.
- [ ] Transfert entre entrepôts, inventaire (articles gelés pendant le comptage).
- [ ] Tableau de bord selon le rôle, export Excel du journal des encaissements.
- [ ] Mode clair / sombre ; aucune requête externe dans l'onglet Réseau (pas de CDN).
- [ ] Logs propres : `tail -n 100 docker-data/logs/harahara.log`.

---

## 6. Mettre à jour la préprod

```bash
git pull
```

```bash
docker compose -f docker-compose.preprod.yml exec -T sauvegarde bash /opt/sauvegarde/sauvegarder.sh maintenant
```

```bash
docker compose -f docker-compose.preprod.yml up -d --build app
```

```bash
docker compose -f docker-compose.preprod.yml logs -f app
```

Seul `app` est reconstruit ; la base est conservée et Flyway n'applique que les nouvelles migrations. `Migration checksum mismatch` signifie qu'une migration déjà appliquée a été modifiée : annuler cette modification et créer une migration `V<n+1>`, ne jamais « réparer » la préprod.

---

## 7. Exploitation courante

| Action | Commande |
|---|---|
| État | `docker compose -f docker-compose.preprod.yml ps` |
| Logs de l'application | `docker compose -f docker-compose.preprod.yml logs -f app` |
| Arrêter / redémarrer (données conservées) | `docker compose -f docker-compose.preprod.yml stop` / `start` |
| Supprimer les conteneurs (données conservées) | `docker compose -f docker-compose.preprod.yml down` |
| Console SQL | `docker compose -f docker-compose.preprod.yml exec db psql -U harahara -d HARAHARA_PREPROD` |
| DBeaver / IntelliJ | `jdbc:postgresql://localhost:5434/HARAHARA_PREPROD`, utilisateur `harahara`, mot de passe de `.env` |
| **Tout remettre à zéro** (⚠ efface la base) | `docker compose -f docker-compose.preprod.yml down -v` |

> ⛔ `down -v` supprime le volume `harahara_preprod_pgdata`, donc toute la base. Après une remise à zéro, `up -d` recrée une base vide : refaire le §4.

---

## 8. Sauvegardes

### 8.1 Fonctionnement

Le service `sauvegarde` (`docker/sauvegarde/sauvegarder.sh`) fait un `pg_dump` **chaque vendredi à 20 h** (heure de Madagascar) dans `docker-data/backups/` :

- premier démarrage : sauvegarde immédiate s'il n'en existe aucune ;
- échéance manquée (Mac éteint, Docker arrêté) : rattrapée au démarrage suivant ;
- échec : nouvel essai toutes les 15 minutes, aucune ancienne sauvegarde supprimée ;
- chaque fichier est relu en entier par `pg_restore` avant d'être conservé ;
- conservation : 12 semaines, et toujours au moins les 12 fichiers les plus récents.

Docker Desktop doit être lancé : activer *Settings → General → Start Docker Desktop when you sign in*.

### 8.2 Contrôler et sauvegarder à la main

```bash
docker compose -f docker-compose.preprod.yml ps sauvegarde
```

`healthy` : la dernière échéance est couverte. Détail :

```bash
tail -n 20 docker-data/backups/sauvegarde.log
```

Sauvegarde immédiate :

```bash
docker compose -f docker-compose.preprod.yml exec -T sauvegarde bash /opt/sauvegarde/sauvegarder.sh maintenant
```

### 8.3 Copie vers un second emplacement (recommandé)

Avec un disque externe ou un NAS monté, par exemple sur `/Volumes/Sauvegardes` :

```bash
mkdir -p /Volumes/Sauvegardes/harahara && touch /Volumes/Sauvegardes/harahara/.harahara-copie
```

```bash
echo "SAUVEGARDE_COPIE_DIR=/Volumes/Sauvegardes/harahara" >> .env
```

```bash
docker compose -f docker-compose.preprod.yml up -d sauvegarde
```

Le fichier `.harahara-copie` prouve que le disque est monté : sans lui, la copie est refusée et signalée. Après avoir rebranché le disque : `docker compose -f docker-compose.preprod.yml restart sauvegarde`.

Les sauvegardes ne sont pas chiffrées : en réserver l'accès.

### 8.4 Restaurer

⚠ Remplace les données actuelles. Faire d'abord une sauvegarde immédiate (§8.2) si la base est lisible.

```bash
docker compose -f docker-compose.preprod.yml stop app
```

```bash
docker compose -f docker-compose.preprod.yml exec -T db pg_restore -U harahara -d HARAHARA_PREPROD --clean --if-exists < docker-data/backups/<fichier>.dump
```

```bash
docker compose -f docker-compose.preprod.yml start app
```

---

## 9. Dépannage

| Symptôme | Cause probable | Solution |
|---|---|---|
| `POSTGRES_PASSWORD manquant dans .env` | `.env` absent ou mal placé | §2 (à la racine, à côté du compose) |
| `password authentication failed for user "harahara"` | `.env` modifié après la création du volume | remettre l'ancien mot de passe, ou `ALTER ROLE harahara PASSWORD '...'` en psql, ou `down -v` |
| `app` redémarre en boucle | base pas prête, port pris, erreur de schéma | `docker compose -f docker-compose.preprod.yml logs app` |
| `relation "utilisateur" does not exist` (§4) | application pas encore démarrée | attendre `Started HaraharaApplication`, relancer |
| `function crypt does not exist` (§4) | `pgcrypto` absent | `docker compose -f docker-compose.preprod.yml exec db psql -U harahara -d HARAHARA_PREPROD -c "CREATE EXTENSION pgcrypto;"` |
| `Schema-validation: missing table/column` | entité JPA en avance sur les migrations | nouvelle migration `V<n+1>` |
| Connexion OK sur le Mac, pas depuis un autre poste | pare-feu, IP, cookie `Secure` | autoriser Docker, vérifier l'IP et `SERVER_SERVLET_SESSION_COOKIE_SECURE=false` |
| Port 8091 ou 5434 déjà utilisé | autre service | changer la partie gauche du mapping `ports` du compose |

---

## 10. Sécurité

Accès en HTTP : sur le réseau, les mots de passe circulent en clair. Acceptable sur un réseau maîtrisé ; sinon, placer un proxy HTTPS (Caddy, `reverse_proxy app:8080`) devant l'application et retirer `SERVER_SERVLET_SESSION_COOKIE_SECURE`. Ne jamais ouvrir le port 8091 sur Internet.
