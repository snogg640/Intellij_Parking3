#!/usr/bin/env bash
# Rejoue la preuve MFA (tests/preuve_keycloak.py) contre le VRAI Keycloak de prk-iam-01.
# S'exécute DANS le conteneur d'outils. Depuis PowerShell, à la racine du dépôt :
#
#   docker run --rm -it -v "${PWD}:/src:ro" -v "$HOME\.ssh:/cles:ro" `
#     prk-ansible-verif bash /src/ansible/outils/preuve-keycloak-vm.sh
#
# Les VM ne sont joignables qu'à travers le routeur : un tunnel SSH (clé du poste)
# relie le port 18080 du conteneur au port 8080 de prk-iam-01.
# La preuve crée 2 comptes de test (abonne-xxxxxx, cree-par-admin-xxxxxx) et les
# supprime à la fin. Le mot de passe admin Keycloak est demandé ici, jamais écrit.
set -euo pipefail
routeur="${SIRIUS_ROUTER_WAN_IP:-172.31.252.32}"
utilisateur="${SIRIUS_SSH_USER:-toto}"
iam="10.10.20.11"

mkdir -p ~/.ssh && chmod 700 ~/.ssh
cp /cles/sirius_parking_ed25519 ~/.ssh/ && chmod 600 ~/.ssh/sirius_parking_ed25519
cp /cles/known_hosts ~/.ssh/known_hosts
printf 'Host *\n    IdentityFile ~/.ssh/sirius_parking_ed25519\n    IdentitiesOnly yes\n    ConnectTimeout 30\n' > ~/.ssh/config

echo "==> Tunnel SSH : localhost:18080 -> $iam:8080 (via le routeur $routeur)"
ssh -f -N -o ExitOnForwardFailure=yes -L 18080:127.0.0.1:8080 -J "$utilisateur@$routeur" "$utilisateur@$iam"

echo "Rien ne s'affiche pendant la frappe : c'est normal."
read -rsp "Mot de passe de l'admin Keycloak (compte admin-sirius) : " KC_ADMIN_PASSWORD; echo
export KC_ADMIN_PASSWORD KC_ADMIN=admin-sirius KC_URL=http://127.0.0.1:18080 PYTHONIOENCODING=utf-8

echo "==> Preuve MFA contre prk-iam-01"
python3 -I /src/ansible/tests/preuve_keycloak.py
