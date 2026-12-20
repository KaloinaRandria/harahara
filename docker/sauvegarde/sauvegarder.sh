#!/usr/bin/env bash
# =====================================================================
# Sauvegarde hebdomadaire ou quotidienne de la base Harahara (service "sauvegarde" de Docker Compose).
#
#   sauvegarder.sh planifier   boucle du service : sauvegarde a chaque echeance
#   sauvegarder.sh maintenant  sauvegarde immediate (avant une mise a jour par exemple)
#   sauvegarder.sh verifier    code retour 0 si la derniere echeance est couverte (healthcheck)
#
# Connexion : PGHOST, PGUSER, PGPASSWORD, PGDATABASE.
# Les dates des noms de fichiers (AAAAMMJJ_HHMMSS) font foi : elles se comparent
# comme du texte et resistent a une copie, contrairement a la date de modification.
# =====================================================================
set -uo pipefail

BASE="${PGDATABASE:?PGDATABASE manquant}"
JOUR="${SAUVEGARDE_JOUR:-5}"                # 1 = lundi ... 7 = dimanche, ou "tous" : chaque jour
HEURE="${SAUVEGARDE_HEURE:-20:00}"
RETENTION="${SAUVEGARDE_RETENTION:-12}"     # en semaines (et nombre minimal de fichiers gardes)
COPIE_ACTIVE="${SAUVEGARDE_COPIE_ACTIVE:-}" # non vide : copie vers /copie

DOSSIER=/sauvegardes
COPIE=/copie
TEMOIN="$COPIE/.harahara-copie"              # prouve que le disque ou le NAS est bien monte
NOUVEL_ESSAI=900                            # secondes d'attente apres un echec
TOLERANCE=7200                              # retard admis avant de signaler un probleme

umask 077   # les sauvegardes contiennent toutes les donnees de l'entreprise

[[ "$JOUR" =~ ^([1-7]|tous)$ ]] || { echo "SAUVEGARDE_JOUR invalide : $JOUR (1 a 7, ou tous)" >&2; exit 2; }
[[ "$HEURE" =~ ^([01][0-9]|2[0-3]):[0-5][0-9]$ ]] || { echo "SAUVEGARDE_HEURE invalide : $HEURE (HH:MM)" >&2; exit 2; }
[[ "$RETENTION" =~ ^[1-9][0-9]*$ ]] || { echo "SAUVEGARDE_RETENTION invalide : $RETENTION" >&2; exit 2; }

journal() {
    echo "$(date '+%Y-%m-%d %H:%M:%S') $*" | tee -a "$DOSSIER/sauvegarde.log"
}

# Sauvegardes terminees d'un dossier, de la plus ancienne a la plus recente
lister() {
    find "$1" -maxdepth 1 -type f -name "${BASE}_[0-9]*_[0-9]*.dump" -printf '%f\n' | sort
}

# Date (AAAAMMJJ_HHMMSS) de la derniere sauvegarde d'un dossier, vide si aucune
derniere() {
    local nom
    nom=$(lister "$1" | tail -n 1)
    nom="${nom#"${BASE}_"}"
    echo "${nom%.dump}"
}

# Derniere echeance passee a l'instant donne (secondes epoch), au format AAAAMMJJ_HHMMSS
echeance() {
    local instant=$1 ecart=0 periode=1 jour cible
    if [[ "$JOUR" != tous ]]; then
        periode=7
        ecart=$(( ($(date -d "@$instant" +%u) - JOUR + 7) % 7 ))
    fi
    jour=$(date -d "@$instant" +%F)
    cible=$(date -d "$jour $HEURE $ecart days ago" +%s)
    if (( cible > instant )); then
        cible=$(date -d "$jour $HEURE $((ecart + periode)) days ago" +%s)
    fi
    date -d "@$cible" +%Y%m%d_%H%M%S
}

# Supprime les fichiers plus vieux que la retention, en gardant toujours les N plus recents
nettoyer() {
    local dossier=$1 limite nom
    limite=$(date -d "$((RETENTION * 7)) days ago" +%Y%m%d_%H%M%S)
    lister "$dossier" | head -n "-$RETENTION" | while read -r nom; do
        if [[ "$nom" < "${BASE}_${limite}.dump" ]]; then
            rm -f -- "$dossier/$nom" && journal "Ancienne sauvegarde supprimee : $dossier/$nom"
        fi
    done
}

# Copie vers le second emplacement tout ce qui y manque (rattrape un disque debranche)
copier() {
    local nom
    [[ -n "$COPIE_ACTIVE" ]] || return 0
    if [[ ! -f "$TEMOIN" ]]; then
        journal "ERREUR copie : fichier .harahara-copie absent, second emplacement non monte ?"
        return 1
    fi
    for nom in $(lister "$DOSSIER"); do
        [[ -f "$COPIE/$nom" ]] && continue
        if cp -- "$DOSSIER/$nom" "$COPIE/$nom.partiel" \
                && cmp -s "$DOSSIER/$nom" "$COPIE/$nom.partiel" \
                && mv -- "$COPIE/$nom.partiel" "$COPIE/$nom"; then
            journal "Copie vers le second emplacement : $nom"
        else
            rm -f -- "$COPIE/$nom.partiel"
            journal "ERREUR copie : $nom"
            return 1
        fi
    done
    nettoyer "$COPIE"
}

# Le fichier ne prend son nom definitif qu'une fois relu en entier : un .dump est toujours
# complet, et une sauvegarde ratee ne declenche aucune suppression.
sauvegarder() {
    local nom partiel
    nom="${BASE}_$(date +%Y%m%d_%H%M%S).dump"
    partiel="$DOSSIER/$nom.partiel"
    rm -f -- "$DOSSIER/${BASE}"_*.dump.partiel
    if ! pg_dump -w -Fc -f "$partiel"; then
        rm -f -- "$partiel"
        journal "ERREUR pg_dump : aucune sauvegarde creee"
        return 1
    fi
    if ! pg_restore -f /dev/null "$partiel" || ! mv -- "$partiel" "$DOSSIER/$nom"; then
        rm -f -- "$partiel"
        journal "ERREUR verification : sauvegarde illisible, supprimee"
        return 1
    fi
    journal "Sauvegarde OK : $nom ($(du -h "$DOSSIER/$nom" | cut -f1))"
    nettoyer "$DOSSIER"
}

# Une seule sauvegarde a la fois (service et lancement manuel)
executer() {
    (
        flock 9
        sauvegarder || exit 1
        copier || exit 3   # la sauvegarde existe, seule la copie a echoue
    ) 9>/tmp/sauvegarde.lock
}

planifier() {
    journal "Planification : jour $JOUR (1 = lundi, tous = quotidienne) a $HEURE, $RETENTION semaines conservees"
    copier
    while true; do
        if [[ "$(derniere "$DOSSIER")" < "$(echeance "$(date +%s)")" ]]; then
            executer
            if (( $? == 1 )); then
                journal "Nouvel essai dans $((NOUVEL_ESSAI / 60)) minutes"
                sleep "$NOUVEL_ESSAI"
                continue
            fi
        fi
        sleep 30
    done
}

verifier() {
    local attendue
    attendue=$(echeance "$(( $(date +%s) - TOLERANCE ))")
    if [[ "$(derniere "$DOSSIER")" < "$attendue" ]]; then
        echo "Aucune sauvegarde depuis l'echeance $attendue"
        return 1
    fi
    if [[ -n "$COPIE_ACTIVE" ]] && { [[ ! -f "$TEMOIN" ]] || [[ "$(derniere "$COPIE")" < "$attendue" ]]; }; then
        echo "Second emplacement absent ou en retard"
        return 1
    fi
    echo "Derniere sauvegarde : $(derniere "$DOSSIER")"
}

case "${1:-}" in
    planifier)  planifier ;;
    maintenant) executer ;;
    verifier)   verifier ;;
    *) echo "Usage : sauvegarder.sh planifier|maintenant|verifier" >&2; exit 2 ;;
esac
