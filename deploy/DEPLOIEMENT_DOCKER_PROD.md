# Déploiement de Harahara en production (petit serveur Ubuntu)

La production tourne sur un **PC Linux dédié** (Ubuntu + Docker Engine) du réseau local, **sans le code source** : le paquet préparé sur le poste de développement contient l'image de l'application, la pile Docker et le script d'installation. La pile est dimensionnée pour une petite machine (2 Go de RAM, 2 cœurs, disque dur), par exemple le Dell Latitude E4300 actuel.

> Docker est le seul mode de déploiement de Harahara. Préprod (sur le poste de développement) : `deploy/DEPLOIEMENT_DOCKER_PREPROD.md`.

---

## 0. Vue d'ensemble

```
 Postes du réseau ──► http://<IP-du-serveur>:8080/harahara
                          │
          ┌───────────────▼──────┐        ┌───────────────────────┐
          │ harahara-prod-app    │  JDBC  │ harahara-prod-db      │
          │ JRE 17, tas 384 Mo   ├───────►│ postgres:16, 64 Mo    │
          │ profil prod          │        │ base HARAHARA_PROD    │
          └──────────────────────┘        └──────────┬────────────┘
                                                     ▲
                          harahara-prod-sauvegarde (pg_dump chaque jour à 20 h)
                          ──► ~/harahara/docker-data/backups
```

| Élément | Valeur |
|---|---|
| Dossier d'installation | `~/harahara` (`.env`, `docker-compose.yml`, sauvegardes) |
| URL | `http://<IP-du-serveur>:8080/harahara` (port : `PORT_HTTP` dans `.env`) |
| Base | `HARAHARA_PROD`, utilisateur `harahara`, aucun port ouvert vers l'extérieur |
| Sauvegarde | chaque jour à 20 h, 12 semaines conservées |
| Journaux de l'application | volume `harahara_prod_logs` (§7) |

**Plafonds mémoire** (Docker arrête puis relance un service qui les dépasse) :

| Service | Plafond | Réglages |
|---|---|---|
| `app` | 768 Mo (`APP_MEMOIRE_MAX`) | tas Java 384 Mo (`JAVA_TAS_MAX`), GC série, 5 connexions à la base, 25 threads web |
| `db` | 384 Mo | `shared_buffers` 64 Mo, 20 connexions au plus |
| `sauvegarde` | 256 Mo | — |

Prévu pour **2 à 5 utilisateurs simultanés**. Au-delà, ou si l'application devient lente, voir §10.

---

## 1. Préparer le serveur (une seule fois)

Sur le serveur, en SSH depuis le poste de développement (`ssh pika-foto@192.168.88.9`).

**Adresse IP fixe** : réservation sur le routeur, ou à défaut adresse fixée dans Ubuntu (`nmcli connection modify <connexion> ipv4.method manual ...`), hors de la plage DHCP du routeur.

**Libérer la mémoire** : sans bureau graphique, Ubuntu laisse environ 600 Mo de plus aux services.

```bash
sudo systemctl set-default multi-user.target
```

```bash
sudo systemctl disable --now cups cups-browsed bluetooth ModemManager whoopsie kerneloops apport 2>/dev/null
```

Mémoire compressée (zram), très utile avec 2 Go :

```bash
sudo apt install -y zram-config
```

**Portable utilisé comme serveur** : ne pas se mettre en veille quand l'écran est fermé.

```bash
sudo sed -i 's/^#\?HandleLidSwitch=.*/HandleLidSwitch=ignore/; s/^#\?HandleLidSwitchExternalPower=.*/HandleLidSwitchExternalPower=ignore/' /etc/systemd/logind.conf
```

Puis `sudo reboot`, et vérifier que le serveur revient sur le réseau (`ssh` à nouveau). En Wi-Fi, le mot de passe du réseau doit être enregistré pour le système (`sudo nmcli -s -g 802-11-wireless-security.psk connection show <connexion>` l'affiche) ; un câble Ethernet reste préférable.

---

## 2. Installer Docker Engine (une seule fois)

Ubuntu 20.04 : le dépôt Docker fournit encore Docker 28.1 et Compose 2.35, sans nouvelles mises à jour. Sur Ubuntu 22.04 ou plus, remplacer `focal` par le nom de la version (`lsb_release -cs`).

```bash
sudo apt update && sudo apt install -y ca-certificates curl && sudo install -m 0755 -d /etc/apt/keyrings
```

```bash
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc && sudo chmod a+r /etc/apt/keyrings/docker.asc
```

```bash
echo "deb [arch=amd64 signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu focal stable" | sudo tee /etc/apt/sources.list.d/docker.list
```

```bash
sudo apt update && sudo apt install -y docker-ce docker-ce-cli containerd.io docker-compose-plugin
```

Journaux Docker limités (sinon ils remplissent le disque), démarrage automatique, utilisation sans `sudo` :

```bash
echo '{ "log-driver": "json-file", "log-opts": { "max-size": "10m", "max-file": "3" } }' | sudo tee /etc/docker/daemon.json && sudo systemctl restart docker
```

```bash
sudo usermod -aG docker $USER && sudo systemctl enable docker containerd
```

Se déconnecter puis se reconnecter, et vérifier :

```bash
docker run --rm hello-world
```

---

## 3. Préparer le paquet (poste de développement)

Depuis la racine du projet, dépôt commité :

```bash
./deploy/prod/preparer_livraison.sh 1.0.0
```

Résultat : `livraison/harahara-1.0.0.tar.gz` (image `linux/amd64` de l'application, pile, scripts, ce guide). Le war est compilé à la vitesse de la machine ; seule l'image d'exécution est construite pour amd64. L'image `postgres:16` n'est pas incluse : le serveur la télécharge au premier lancement (accès Internet nécessaire ce jour-là).

Marquer la version livrée :

```bash
git tag prod-1.0.0
```

Copier le paquet sur le serveur :

```bash
scp livraison/harahara-1.0.0.tar.gz pika-foto@192.168.88.9:~
```

---

## 4. Installer (première fois)

Sur le serveur :

```bash
tar -xzf harahara-1.0.0.tar.gz && bash harahara-1.0.0/installer.sh admin@entreprise.mg
```

Le script :
1. vérifie Docker et la mémoire ;
2. copie la pile dans `~/harahara` et crée `.env` avec un mot de passe de base aléatoire ;
3. charge l'image, démarre la base, fait une première sauvegarde ;
4. démarre l'application (Flyway crée le schéma ; **compter 3 à 10 minutes** sur un vieux processeur) ;
5. crée le compte `admin` et affiche son **mot de passe provisoire** (une seule fois).

Puis, depuis un poste du réseau :
1. Ouvrir l'URL affichée, se connecter avec `admin` : le changement de mot de passe est imposé.
2. Régler les paramètres (société, TVA, remise maximale vendeur), les référentiels et les entrepôts.
3. Créer les utilisateurs, dont au moins un **MAKER** et un **CHECKER distincts**.

> ⚠ Copier `~/harahara/.env` en lieu sûr (clé USB) : sans lui, l'application ne peut plus se connecter à la base existante.

```bash
scp pika-foto@192.168.88.9:~/harahara/.env ./harahara-prod.env
```

---

## 5. Mettre à jour

Préparer un nouveau paquet (§3, numéro de version supérieur), le copier sur le serveur, puis :

```bash
tar -xzf harahara-1.1.0.tar.gz && bash harahara-1.1.0/installer.sh
```

Le script garde `.env` et les données, **sauvegarde la base avant de changer de version**, puis redémarre l'application ; Flyway n'applique que les nouvelles migrations. Les dossiers `harahara-x.y.z` décompressés peuvent ensuite être supprimés.

Revenir à la version précédente : relancer l'`installer.sh` de l'ancien paquet **seulement si la nouvelle version n'a ajouté aucune migration** ; sinon restaurer la sauvegarde faite avant la mise à jour (§8.4) avant de relancer l'ancien paquet.

---

## 6. Démarrage automatique

Docker démarre avec le serveur et relance les trois services (`restart: unless-stopped`). Après une coupure de courant, l'application est de nouveau disponible quelques minutes après le démarrage du PC. Laisser le portable **branché sur secteur** : la batterie sert d'onduleur.

---

## 7. Exploitation courante

Toutes les commandes depuis `~/harahara` (`cd ~/harahara`).

| Action | Commande |
|---|---|
| État des services | `docker compose ps` |
| Mémoire utilisée par service | `docker stats --no-stream` |
| Mémoire du serveur | `free -h` |
| Journaux Docker de l'application | `docker compose logs --tail 100 app` |
| Fichier de log de l'application | `docker compose exec app tail -n 100 /app/logs/harahara.log` |
| Arrêter / redémarrer (données conservées) | `docker compose stop` / `docker compose start` |
| Console SQL | `docker compose exec db psql -U harahara -d HARAHARA_PROD` |

> ⛔ Ne jamais lancer `docker compose down -v` : `-v` supprime le volume `harahara_prod_pgdata`, donc toute la base.

---

## 8. Sauvegardes

### 8.1 Fonctionnement

Le service `sauvegarde` fait un `pg_dump` **chaque jour à 20 h** dans `~/harahara/docker-data/backups/` (réglable dans `.env` : `SAUVEGARDE_JOUR`, `SAUVEGARDE_HEURE`, puis `docker compose up -d sauvegarde`). Une échéance manquée (serveur éteint) est rattrapée au démarrage ; chaque fichier est relu par `pg_restore` avant d'être conservé ; 12 semaines sont gardées.

### 8.2 Contrôler et sauvegarder à la main

```bash
docker compose ps sauvegarde && tail -n 20 docker-data/backups/sauvegarde.log
```

```bash
docker compose exec -T sauvegarde bash /opt/sauvegarde/sauvegarder.sh maintenant
```

### 8.3 Copie hors du serveur (indispensable)

Un seul disque, vieux de plusieurs années : les sauvegardes doivent aussi exister ailleurs.

**Depuis un autre poste**, régulièrement :

```bash
scp -r pika-foto@192.168.88.9:~/harahara/docker-data/backups ./sauvegardes-harahara
```

**Ou sur une clé USB / un disque branché en permanence** sur le serveur, monté par exemple sur `/media/sauvegardes` :

```bash
sudo mkdir -p /media/sauvegardes/harahara && sudo touch /media/sauvegardes/harahara/.harahara-copie
```

Puis dans `~/harahara/.env`, décommenter `SAUVEGARDE_COPIE_DIR=/media/sauvegardes/harahara`, et :

```bash
docker compose up -d sauvegarde
```

Le fichier `.harahara-copie` prouve que le disque est monté : sans lui, la copie est refusée et signalée. Les sauvegardes ne sont pas chiffrées : en réserver l'accès.

### 8.4 Restaurer

⚠ Remplace les données actuelles. Faire d'abord une sauvegarde (§8.2) si la base est lisible.

```bash
docker compose stop app
```

```bash
docker compose exec -T db pg_restore -U harahara -d HARAHARA_PROD --clean --if-exists < docker-data/backups/<fichier>.dump
```

```bash
docker compose start app
```

---

## 9. Dépannage

| Symptôme | Cause probable | Solution |
|---|---|---|
| `permission denied ... docker.sock` | session ouverte avant l'ajout au groupe `docker` | se déconnecter / reconnecter |
| L'installation s'arrête à « Démarrage de l'application » | démarrage très lent ou erreur | `docker compose logs app` ; relancer `installer.sh` |
| Les fichiers statiques s'affichent mais la page de connexion ne répond jamais | aléa du système épuisé (vieux processeur, noyau < 5.6) : la création de session bloque | `sudo apt install -y haveged` ; l'option `-Djava.security.egd=file:/dev/./urandom` de la pile l'évite aussi |
| `app` redémarre en boucle, `OutOfMemoryError` ou `Exited (137)` | mémoire insuffisante | §10 |
| Tout est lent, le disque gratte | le serveur utilise le disque comme mémoire | `free -h` : bureau graphique coupé ? zram installé ? §10 |
| `password authentication failed for user "harahara"` | `.env` remplacé après la création de la base | remettre l'ancien `.env` |
| `Une base Harahara existe deja mais .env est absent` | `.env` perdu ou dossier changé | remettre la copie de `.env` (§4) dans `~/harahara` |
| Accessible depuis le serveur mais pas depuis un poste | IP, port, pare-feu | `curl -I http://localhost:8080/harahara/login` sur le serveur ; `sudo ufw status` |
| Plus d'accès après un redémarrage, en Wi-Fi | mot de passe Wi-Fi lié à la session graphique | §1, ou câble Ethernet |

---

## 10. Si la machine est trop juste

Par ordre d'efficacité :
1. **4 Go de RAM** (2 × 2 Go DDR2-800 SO-DIMM sur le Latitude E4300) : dans `~/harahara/.env`, passer `JAVA_TAS_MAX=768m` et `APP_MEMOIRE_MAX=1g`, puis `docker compose up -d app`. Ces réglages sont conservés par les mises à jour.
2. **SSD** à la place du disque dur : démarrage, base et sauvegardes nettement plus rapides.
3. **Câble Ethernet** plutôt que Wi-Fi.

---

## 11. Sécurité

Accès en HTTP : sur le réseau, les mots de passe circulent en clair. Acceptable sur un réseau local maîtrisé ; ne jamais ouvrir le port 8080 sur Internet. Garder `.env` et les sauvegardes hors de portée des utilisateurs. Ubuntu 20.04 ne reçoit plus de correctifs de sécurité standard : prévoir le passage à Ubuntu 22.04 ou 24.04.
