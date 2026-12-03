#!/usr/bin/env bash
# Lance ansible-playbook depuis un poste Windows (sans WSL), dans le conteneur
# d'outils (image construite par tests/verifier.sh), avec la clé SSH du poste.
# Ce script s'exécute DANS le conteneur. Depuis PowerShell, à la racine du dépôt :
#
#   docker run --rm -it -v "${PWD}:/src:ro" -v "$HOME\.ssh:/cles:ro" -v "${PWD}\sessions:/journal" `
#     -e SIRIUS_SSH_USER=toto -e SIRIUS_ROUTER_WAN_IP=172.31.252.32 `
#     prk-ansible-verif bash /src/ansible/outils/conteneur-ansible.sh playbooks/keycloak.yml --check --diff
#
# Montages : dépôt sur /src (lecture seule), dossier .ssh du poste sur /cles
# (lecture seule, clé sirius_parking_ed25519 + known_hosts), journaux sur /journal.
# Les mots de passe (sudo, admin Keycloak) sont demandés ici, tapés par la personne
# qui lance : ils ne sont jamais écrits sur disque ni dans le journal.
set -euo pipefail

cp -r /src /work && chmod -R go-w /work   # Ansible ignore ansible.cfg dans un dossier ouvert à tous

mkdir -p ~/.ssh && chmod 700 ~/.ssh
cp /cles/sirius_parking_ed25519 ~/.ssh/ && chmod 600 ~/.ssh/sirius_parking_ed25519
cp /cles/known_hosts ~/.ssh/known_hosts
cat > ~/.ssh/config <<'EOF'
Host *
    IdentityFile ~/.ssh/sirius_parking_ed25519
    IdentitiesOnly yes
    ConnectTimeout 30
EOF

if [[ ( " $* " == *keycloak* || " $* " == *services* ) && -z "${SIRIUS_KEYCLOAK_ADMIN_PASSWORD:-}" ]]; then
  echo "Rien ne s'affiche pendant la frappe : c'est normal."
  echo "Keycloak déjà installé : retaper le mot de passe choisi au 1er déploiement (compte admin-sirius)."
  while :; do
    read -rsp "Mot de passe de l'admin Keycloak (12 caractères min.) : " mdp1; echo
    if (( ${#mdp1} < 12 )); then
      echo "  Trop court (${#mdp1} caractères, il en faut 12). Recommence."; continue
    fi
    read -rsp "Retape-le pour confirmer : " mdp2; echo
    [[ "$mdp1" == "$mdp2" ]] && break
    echo "  Les deux saisies sont différentes. Recommence."
  done
  export SIRIUS_KEYCLOAK_ADMIN_PASSWORD="$mdp1"; unset mdp1 mdp2
  echo "  Mot de passe admin Keycloak accepté (note-le : compte admin-sirius)."
fi

journal="/journal/ansible-$(date +%Y%m%d-%H%M%S).log"
cd /work/ansible
echo "==> ansible-playbook $* (journal : sessions/$(basename "$journal"))"
# -K : Ansible demande le mot de passe sudo du compte SSH (« BECOME password »)
ansible-playbook "$@" -K 2>&1 | tee "$journal"
exit "${PIPESTATUS[0]}"
