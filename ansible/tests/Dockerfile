# Image d'outils pour vérifier la description Ansible (tests/verifier.sh, puis Jenkins)
# et pour la lancer depuis Windows (outils/conteneur-ansible.sh : il faut le client SSH).
# Construite avec le dossier ansible/ comme contexte (pour requirements.yml).
FROM python:3.12-slim
RUN apt-get update -qq \
 && apt-get install -y -qq --no-install-recommends git openssh-client >/dev/null \
 && rm -rf /var/lib/apt/lists/*
RUN pip install --no-cache-dir -q "ansible-core==2.18.*" "ansible-lint==26.*"
COPY requirements.yml /tmp/requirements.yml
RUN ansible-galaxy collection install -r /tmp/requirements.yml
