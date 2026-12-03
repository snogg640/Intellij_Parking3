#!/usr/bin/env bash
# Vérifie la description Ansible sans toucher aucune VM : tout tourne dans Docker.
#   1. ansible-lint
#   2. ansible-playbook --syntax-check sur playbooks/site.yml
#   3. rendu des templates de toutes les machines de l'inventaire (tests/rendu.yml) :
#      Netplan, nftables du routeur, sirius.properties + kafka.service de prk-data-01,
#      realm Keycloak de prk-iam-01 (JSON rendu validé)
#   4. netplan generate (Ubuntu 24.04) sur chaque Netplan rendu
#   5. nft -c (Debian) sur le nftables.conf rendu du routeur
# Usage (depuis n'importe où) : ansible/tests/verifier.sh
# Prérequis : Docker. Sous Windows, lancer depuis Git Bash.
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash : ne pas réécrire les chemins passés à docker

ici="$(cd "$(dirname "$0")" && pwd)"
racine="$(cd "$ici/../.." && { pwd -W 2>/dev/null || pwd; })"   # pwd -W : chemin C:/… sous Git Bash
image=prk-ansible-verif
volume="prk-rendu-$$"

echo "==> Image d'outils ($image)"
docker build -q -t "$image" -f "$racine/ansible/tests/Dockerfile" "$racine/ansible" >/dev/null

docker volume create "$volume" >/dev/null
trap 'docker volume rm -f "$volume" >/dev/null' EXIT

# Copie du dépôt dans le conteneur : le montage reste en lecture seule et Ansible
# accepte ansible.cfg (il l'ignore dans un dossier accessible en écriture à tous,
# ce qui est le cas d'un montage depuis Windows).
echo "==> ansible-lint, syntax-check, rendu des templates"
docker run --rm -w / \
  -v "$racine:/src:ro" -v "$volume:/rendu" \
  -e SIRIUS_SSH_USER=verif -e SIRIUS_ROUTER_WAN_IP=192.0.2.1 -e RENDU_DIR=/rendu \
  "$image" sh -c '
    cp -r /src /work && chmod -R go-w /work && cd /work/ansible || exit 1
    rc=0   # on lance les trois étapes même si l une échoue, pour tout voir d un coup
    ansible-lint || rc=1
    ansible-playbook playbooks/site.yml --syntax-check || rc=1
    ansible-playbook tests/rendu.yml || rc=1
    echo "Fichiers rendus :"; find /rendu -type f | sort
    for f in /rendu/*/*.json; do
      python3 -m json.tool "$f" >/dev/null && echo "JSON valide  $f" || { echo "JSON invalide  $f"; rc=1; }
    done
    exit $rc'

echo "==> netplan generate (Ubuntu 24.04)"
docker run --rm -v "$volume:/rendu:ro" ubuntu:24.04 sh -ec '
  apt-get update -qq >/dev/null && apt-get install -y -qq netplan.io >/dev/null 2>&1
  for d in /rendu/*/; do
    rm -f /etc/netplan/* && cp "$d/00-installer-config.yaml" /etc/netplan/ && chmod 600 /etc/netplan/*
    # Sortie affichée seulement en cas d erreur : sans systemd dans le conteneur,
    # netplan se plaint de ne pas pouvoir le recharger (sans effet sur le code retour).
    if out=$(netplan generate 2>&1); then echo "OK  $(basename "$d")"
    else echo "KO  $(basename "$d")"; echo "$out"; exit 1; fi
  done'

echo "==> nft -c (nftables du routeur)"
docker run --rm --cap-add=NET_ADMIN -v "$volume:/rendu:ro" debian:stable-slim sh -ec '
  apt-get update -qq >/dev/null && apt-get install -y -qq nftables >/dev/null 2>&1
  nft -c -f /rendu/prk-routage-01/nftables.conf && echo "OK  prk-routage-01/nftables.conf"'

echo "==> Tout est vert"
