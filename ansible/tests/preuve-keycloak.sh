#!/usr/bin/env bash
# Preuve que Keycloak impose le MFA, sans toucher aucune VM : tout tourne dans Docker.
#   1. rend le realm avec la tâche Ansible du rôle (tests/rendu.yml)
#   2. démarre l'image Keycloak du rôle, avec les mêmes options que
#      roles/keycloak/tasks/main.yml, et importe ce realm
#   3. rejoue le parcours de l'application (tests/preuve_keycloak.py)
# Usage (depuis n'importe où) : ansible/tests/preuve-keycloak.sh
# Prérequis : Docker. Sous Windows, lancer depuis Git Bash. Durée : 2 à 3 minutes.
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash : ne pas réécrire les chemins passés à docker

ici="$(cd "$(dirname "$0")" && pwd)"
racine="$(cd "$ici/../.." && { pwd -W 2>/dev/null || pwd; })"   # pwd -W : chemin C:/… sous Git Bash
outils=prk-ansible-verif
image_kc="$(sed -n 's/^keycloak_image: *//p' "$ici/../roles/keycloak/defaults/main.yml")"
memoire="$(sed -n 's/^keycloak_memoire_max: *//p' "$ici/../roles/keycloak/defaults/main.yml")"
id="prk-preuve-kc-$$"
admin_mdp="$(od -An -N18 -tx1 /dev/urandom | tr -d ' \n')"   # jetable, jamais écrit sur disque

nettoyer() {
  docker rm -f "$id" >/dev/null 2>&1 || true
  docker volume rm -f "$id" >/dev/null 2>&1 || true
}
trap nettoyer EXIT

echo "==> Image d'outils ($outils)"
docker build -q -t "$outils" -f "$racine/ansible/tests/Dockerfile" "$racine/ansible" >/dev/null

echo "==> Rendu du realm par Ansible"
docker volume create "$id" >/dev/null
docker run --rm -w / -v "$racine:/src:ro" -v "$id:/import" -e RENDU_DIR=/tmp/rendu "$outils" sh -ec '
  cp -r /src /work && chmod -R go-w /work && cd /work/ansible
  ansible-playbook tests/rendu.yml --limit keycloak >/tmp/rendu.log 2>&1 || { cat /tmp/rendu.log; exit 1; }
  cp /tmp/rendu/prk-iam-01/realm-sirius-parking.json /import/ && chmod 644 /import/*'

echo "==> Démarrage de $image_kc (local, jetable, mémoire max $memoire comme sur la VM)"
docker run -d --name "$id" --memory="$memoire" \
  -v "$id:/opt/keycloak/data/import:ro" \
  -e KC_DB=dev-file -e KC_HTTP_ENABLED=true -e KC_HOSTNAME_STRICT=false -e KC_HEALTH_ENABLED=true \
  -e KC_BOOTSTRAP_ADMIN_USERNAME=admin-preuve -e KC_BOOTSTRAP_ADMIN_PASSWORD="$admin_mdp" \
  "$image_kc" start --import-realm >/dev/null

# La preuve partage le réseau du conteneur Keycloak et l'appelle par 127.0.0.1 :
# mêmes conditions que sur la VM à travers le tunnel SSH (cookies « Secure » sur localhost).
echo "==> Parcours de l'application (par 127.0.0.1, comme à travers le tunnel vers la VM)"
if ! docker run --rm --network "container:$id" -v "$racine/ansible/tests:/t:ro" \
     -e KC_URL=http://127.0.0.1:8080 -e KC_ADMIN=admin-preuve -e KC_ADMIN_PASSWORD="$admin_mdp" \
     -e PYTHONIOENCODING=utf-8 "$outils" python3 -I /t/preuve_keycloak.py; then
  echo "--- journal Keycloak (fin) ---"; docker logs "$id" 2>&1 | tail -20
  exit 1
fi
