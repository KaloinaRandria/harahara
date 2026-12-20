#!/usr/bin/env bash
# =====================================================================
# Construit le paquet a installer sur le serveur (image de l'application comprise, sans code source).
#
#   ./deploy/prod/preparer_livraison.sh 1.0.0   ->  livraison/harahara-1.0.0.tar.gz
#
# PLATEFORME=linux/arm64 pour un serveur ARM (defaut : linux/amd64, PC Intel / AMD).
# L'image postgres:16 n'est pas fournie : le serveur la telecharge au premier lancement.
# =====================================================================
set -euo pipefail

VERSION="${1:-}"
PLATEFORME="${PLATEFORME:-linux/amd64}"
[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "Usage : $0 <version>, par exemple 1.0.0" >&2; exit 2; }

cd "$(dirname "$0")/../.."
NOM="harahara-$VERSION"
DOSSIER="livraison/$NOM"
[[ ! -e "$DOSSIER" && ! -e "$DOSSIER.tar.gz" ]] || { echo "$DOSSIER existe deja : changer de version ou le supprimer." >&2; exit 1; }
[[ -z "$(git status --porcelain)" ]] || echo "Attention : modifications non commitees incluses dans la version $VERSION." >&2

mkdir -p "$DOSSIER/images" "$DOSSIER/sql" "$DOSSIER/docker/prod"
trap 'echo "Echec : paquet incomplet dans $DOSSIER, a supprimer." >&2' ERR

# Export direct en fichier : les images locales (preprod) ne sont pas touchees
echo ">> Image harahara:$VERSION ($PLATEFORME)"
docker buildx build --platform "$PLATEFORME" --provenance=false -t "harahara:$VERSION" \
    --output "type=docker,dest=$DOSSIER/images/harahara-$VERSION.tar" .

sed "s/VERSION_LIVREE/$VERSION/" docker-compose.prod.yml > "$DOSSIER/docker-compose.yml"
cp -R docker/prod/initdb "$DOSSIER/docker/prod/"
cp -R docker/sauvegarde "$DOSSIER/docker/"
cp deploy/sql/02_creer_admin.sql "$DOSSIER/sql/"
cp deploy/prod/installer.sh deploy/prod/env.example deploy/DEPLOIEMENT_DOCKER_PROD.md "$DOSSIER/"
chmod +x "$DOSSIER/installer.sh" "$DOSSIER/docker/sauvegarde/sauvegarder.sh"
find "$DOSSIER" -name .DS_Store -delete

# tar plutot que zip : toujours present sur Ubuntu ; COPYFILE_DISABLE evite les fichiers ._* de macOS
(cd livraison && COPYFILE_DISABLE=1 tar -czf "$NOM.tar.gz" "$NOM")
echo ">> Paquet pret : $DOSSIER.tar.gz ($(du -h "$DOSSIER.tar.gz" | cut -f1))"
