#!/usr/bin/env bash
# =====================================================================
# Installation ET mise a jour de Harahara sur le serveur Linux (Ubuntu + Docker Engine).
#
#   bash installer.sh [email-admin]
#
# Lancer depuis le dossier du paquet decompresse. La pile est installee dans ~/harahara
# (variable DOSSIER_INSTALLATION pour en changer) : les paquets suivants s'y installent aussi.
# Relancable sans risque : le mot de passe de la base et les donnees sont conserves,
# et une sauvegarde precede tout changement de version.
# =====================================================================
set -euo pipefail

PAQUET="$(cd "$(dirname "$0")" && pwd)"
CIBLE="${DOSSIER_INSTALLATION:-$HOME/harahara}"
EMAIL_ADMIN="${1:-admin@harahara.local}"

etape()   { printf '\n\033[36m>> %s\033[0m\n' "$1"; }
avertir() { printf '\033[33mAttention : %s\033[0m\n' "$1"; }
arreter() { printf '\n\033[31mERREUR : %s\033[0m\n' "$1" >&2; exit 1; }

# Lettres et chiffres sans caracteres ambigus : rien a proteger dans .env ou en ligne de commande
mot_de_passe() {
    local brut
    brut="$(head -c 2000 /dev/urandom | LC_ALL=C tr -dc 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789')"
    printf '%s' "${brut:0:$1}"
}

etape "Verification de Docker"
command -v docker >/dev/null || arreter "Docker n'est pas installe (voir le guide, section 2)."
docker info >/dev/null 2>&1 || arreter "Docker ne repond pas. Lancer 'sudo systemctl start docker', ou se deconnecter / reconnecter apres l'ajout au groupe docker."
docker compose version >/dev/null 2>&1 || arreter "Docker Compose v2 absent : sudo apt install docker-compose-plugin"
arch="$(docker version --format '{{.Server.Arch}}')"
[[ "$arch" == amd64 ]] || avertir "processeur $arch, image prevue pour amd64."
ls "$PAQUET"/images/*.tar >/dev/null 2>&1 || arreter "Aucune image dans $PAQUET/images : lancer ce script depuis le paquet decompresse."
memoire=$(awk '/MemTotal/ { print int($2 / 1024) }' /proc/meminfo 2>/dev/null || echo 0)
if (( memoire > 0 && memoire < 3000 )) && [[ "$(systemctl get-default 2>/dev/null)" == graphical.target ]]; then
    avertir "${memoire} Mo de RAM et bureau graphique actif : le desactiver (sudo systemctl set-default multi-user.target)."
fi

etape "Copie de la pile dans $CIBLE"
mkdir -p "$CIBLE/docker-data/backups"
if [[ "$PAQUET" != "$(cd "$CIBLE" && pwd)" ]]; then
    # Copie PAR-DESSUS, sans supprimer les dossiers : les conteneurs en marche les montent,
    # et un dossier recree ne serait plus vu par eux.
    mkdir -p "$CIBLE/docker" "$CIBLE/sql"
    cp -R "$PAQUET/docker/." "$CIBLE/docker/"
    cp -R "$PAQUET/sql/." "$CIBLE/sql/"
    cp "$PAQUET/docker-compose.yml" "$PAQUET/env.example" "$PAQUET/installer.sh" "$PAQUET/DEPLOIEMENT_DOCKER_PROD.md" "$CIBLE/"
fi
cd "$CIBLE"

if [[ ! -e .env ]]; then
    if [[ -n "$(docker volume ls -q --filter name=harahara_prod_pgdata)" ]]; then
        arreter "Une base Harahara existe deja mais $CIBLE/.env est absent. Remettre l'ancien .env, puis relancer."
    fi
    etape "Creation du fichier .env (mot de passe de la base)"
    ( umask 077; sed "s/A_GENERER/$(mot_de_passe 32)/" env.example > .env )
fi

etape "Chargement de l'image de l'application (quelques minutes)"
for image in "$PAQUET"/images/*.tar; do
    docker load -i "$image" || arreter "Chargement impossible : $image"
done

etape "Demarrage de la base (telechargement de postgres:16 la premiere fois)"
docker compose up -d --wait db || arreter "La base ne demarre pas. Voir : docker compose logs db"

etape "Sauvegarde avant changement"
docker compose up -d sauvegarde || arreter "Le service de sauvegarde ne demarre pas."
code=0
docker compose exec -T sauvegarde bash /opt/sauvegarde/sauvegarder.sh maintenant || code=$?
if (( code == 3 )); then
    avertir "sauvegarde faite, mais pas sa copie sur le second emplacement."
elif (( code != 0 )); then
    arreter "Sauvegarde impossible : l'application n'a pas ete modifiee."
fi

etape "Demarrage de l'application (jusqu'a 10 minutes sur un petit serveur)"
docker compose up -d --wait --wait-timeout 900 app || arreter "L'application ne demarre pas. Voir : docker compose logs app"

nombre="$(docker compose exec -T db psql -U harahara -d HARAHARA_PROD -At -c 'select count(*) from utilisateur')" \
    || arreter "Lecture des comptes impossible."
mdp_admin=""
if [[ "$nombre" == 0 ]]; then
    etape "Creation du compte admin"
    mdp_admin="$(mot_de_passe 12)"
    docker compose exec -T db psql -q -U harahara -d HARAHARA_PROD -v "mdp=$mdp_admin" -v "email=$EMAIL_ADMIN" \
        -f /opt/sql/02_creer_admin.sql >/dev/null || arreter "Creation du compte admin impossible."
fi

docker image prune -f >/dev/null 2>&1 || true   # couches orphelines des versions precedentes

port="$(sed -n 's/^PORT_HTTP=\([0-9]*\).*/\1/p' .env | head -n 1)"
ip="$(hostname -I 2>/dev/null | awk '{ print $1 }' || true)"
printf '\n\033[32mHarahara est pret : http://%s:%s/harahara\033[0m\n' "${ip:-localhost}" "${port:-8080}"
if [[ -n "$mdp_admin" ]]; then
    echo "Identifiant : admin"
    echo "Mot de passe provisoire : $mdp_admin  (a changer a la premiere connexion, il ne sera plus affiche)"
    echo "Conserver une copie de $CIBLE/.env en lieu sur."
fi
