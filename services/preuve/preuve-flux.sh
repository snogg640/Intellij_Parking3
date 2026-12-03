#!/usr/bin/env bash
# Preuve de bout en bout du cas d'usage sécurité, sans toucher aucune VM : tout tourne dans Docker.
#   1. rend le realm Keycloak avec la tâche Ansible du rôle (ansible/tests/rendu.yml)
#   2. démarre Keycloak, Kafka, Réservation et Accès (services/docker-compose.yml)
#   3. lit dans Keycloak le secret du compte machine service-acces et le donne au service Accès
#   4. joue l'histoire complète (preuve_flux.py) : inscription + MFA, réservation, paiement,
#      QR, borne, attaques refusées, sortie
#   5. lit les événements publiés dans Kafka (topics reservations et acces)
# Usage (depuis n'importe où) : services/preuve/preuve-flux.sh
# Prérequis : Docker. Sous Windows, lancer depuis Git Bash. Durée : 4 à 6 minutes (1re fois : plus).
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash : ne pas réécrire les chemins passés à docker

ici="$(cd "$(dirname "$0")" && pwd)"
racine="$(cd "$ici/../.." && { pwd -W 2>/dev/null || pwd; })"     # pwd -W : chemin C:/… sous Git Bash
services="$(cd "$ici/.." && { pwd -W 2>/dev/null || pwd; })"
outils=prk-ansible-verif
reseau=prk-preuve_default
export KC_ADMIN_PASSWORD="$(od -An -N18 -tx1 /dev/urandom | tr -d ' \n')"   # jetable, jamais écrit
export QR_DUREE=PT20S        # QR courts pour tester leur expiration sans attendre 2 min
compose() { docker compose -f "$services/docker-compose.yml" "$@"; }

nettoyer() {
  compose down -v --remove-orphans >/dev/null 2>&1 || true
  docker volume rm -f prk-preuve-realm >/dev/null 2>&1 || true
}
trap nettoyer EXIT
nettoyer

echo "==> Images (outils, reservation-service, acces-service)"
docker build -q -t "$outils" -f "$racine/ansible/tests/Dockerfile" "$racine/ansible" >/dev/null
compose build -q

echo "==> Rendu du realm par Ansible (même tâche que le déploiement sur prk-iam-01)"
docker volume create prk-preuve-realm >/dev/null
docker run --rm -w / -v "$racine:/src:ro" -v prk-preuve-realm:/import -e RENDU_DIR=/tmp/rendu "$outils" sh -ec '
  cp -r /src /work && chmod -R go-w /work && cd /work/ansible
  ansible-playbook tests/rendu.yml --limit keycloak >/tmp/rendu.log 2>&1 || { cat /tmp/rendu.log; exit 1; }
  cp /tmp/rendu/prk-iam-01/realm-sirius-parking.json /import/ && chmod 644 /import/*'

echo "==> Démarrage de Keycloak, Kafka et Réservation"
compose up -d keycloak kafka reservation

lancer_python() {
  docker run --rm --network "$reseau" -v "$racine:/src:ro" \
    -e KC_URL=http://keycloak:8080 -e RESERVATION_URL=http://reservation:8082 -e ACCES_URL=http://acces:8083 \
    -e KC_ADMIN=admin-preuve -e KC_ADMIN_PASSWORD -e QR_DUREE_SECONDES=20 -e PYTHONIOENCODING=utf-8 \
    "$outils" python3 -I /src/services/preuve/preuve_flux.py "$@"
}

echo "==> Secret du compte machine service-acces lu dans Keycloak (jamais affiché), démarrage d'Accès"
ACCES_CLIENT_SECRET="$(lancer_python --secret service-acces)"
export ACCES_CLIENT_SECRET
compose up -d acces

echo "==> Histoire complète"
journal="$(mktemp)"
rc=0
lancer_python | tee "$journal" || rc=1
rid="$(sed -n 's/^RESERVATION_ID=//p' "$journal" | tr -d '\r')"

echo
echo "==> Événements publiés dans Kafka"
lire() { compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
           --topic "$1" --from-beginning --timeout-ms 10000 2>/dev/null | tr -d '\r' || true; }
resa="$(lire reservations)"; acces="$(lire acces)"
echo "--- topic reservations (service Réservation)"; echo "$resa"
echo "--- topic acces (service Accès)"; echo "$acces"
echo
controle() { if eval "$2"; then echo "OK     $1"; else echo "ÉCHEC  $1"; rc=1; fi; }
controle "réservation créée puis payée (RESERVATION_CREATED, RESERVATION_PAID)" \
  'grep -q "\"type\":\"RESERVATION_CREATED\",\"reservationId\":$rid," <<<"$resa" && grep -q "\"type\":\"RESERVATION_PAID\",\"reservationId\":$rid," <<<"$resa"'
controle "entrée autorisée publiée (ENTREE)" 'grep -q "\"type\":\"ENTREE\".*\"reservationId\":$rid," <<<"$acces"'
controle "sortie publiée avec la durée de stationnement (SORTIE + dureeSecondes)" \
  'grep -q "\"type\":\"SORTIE\".*\"reservationId\":$rid,.*\"dureeSecondes\"" <<<"$acces"'
controle "tentatives refusées journalisées (REFUS avec la raison)" '[ "$(grep -c "\"type\":\"REFUS\"" <<<"$acces")" -ge 4 ]'
duree="$(grep -o '"dureeSecondes":[0-9]*' <<<"$acces" | cut -d: -f2 | awk '{s+=$1; n++} END {if (n) printf "%d s sur %d sortie(s)", s/n, n}')"
echo "       KPI durée moyenne de stationnement (aperçu) : ${duree:-aucune sortie}"

echo
if [ "$rc" -eq 0 ]; then echo "PREUVE DE BOUT EN BOUT OK"; else
  echo "PREUVE DE BOUT EN BOUT EN ÉCHEC"; echo "--- journaux (fin)"; compose logs --tail 30 acces reservation; fi
exit "$rc"
