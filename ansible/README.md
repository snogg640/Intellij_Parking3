# Ansible (à titre indicatif)

Ces fichiers **décrivent** l'infrastructure ; ils n'ont pas été appliqués : les VM ont été configurées à la main.
Seule exception : `playbooks/keycloak.yml`, lancé seul sur `prk-iam-01` (voir `roles/keycloak/README.md`).

## Principe : aucune valeur en dur dans les rôles

| Où | Quoi |
|---|---|
| `inventory/group_vars/all.yml` | VLAN (id, sous-réseau, interface du routeur), DNS, versions |
| `inventory/hosts.yml` | Les machines : nom, VLAN, numéro d'hôte, services |
| `roles/*/templates` | Modèles Jinja2 : IP, passerelle, interfaces sont **calculées** depuis les variables |

Changer un VLAN, un DNS ou le nom d'une VM = modifier une seule variable.
L'IP d'une VM = `préfixe du VLAN` + `host_id` (ex. services + 11 → `10.10.20.11`).

## Variables d'environnement (rien de sensible dans Git)

```
export SIRIUS_SSH_USER=<utilisateur>
export SIRIUS_ROUTER_WAN_IP=<IP du routeur sur le réseau de l'école>
export SIRIUS_KEYCLOAK_ADMIN_PASSWORD=<mot de passe admin Keycloak>   # playbooks/keycloak.yml seulement
```

## Utilisation (simulation sans rien modifier)

```
cd ansible
ansible-galaxy collection install -r requirements.yml
ansible-inventory --graph
ansible-playbook playbooks/site.yml --syntax-check
ansible-playbook playbooks/site.yml --check --diff
```

`group_vars/` est rangé **à côté de l'inventaire** (`inventory/group_vars/`) : c'est le seul
endroit que lisent à la fois `ansible-playbook playbooks/…` et `ansible-inventory`.
Placé dans `ansible/group_vars/`, il n'est pas chargé par les playbooks (`'vlans' is undefined`).

## Vérifier sans toucher aux VM

```
ansible/tests/verifier.sh
```

Tout tourne dans Docker (sous Windows : depuis Git Bash) : `ansible-lint`, `--syntax-check`,
rendu des templates de toutes les machines (`tests/rendu.yml` : Netplan, nftables, broker
et service Kafka, realm Keycloak dont le JSON est validé), puis `netplan generate`
(Ubuntu 24.04) sur chaque Netplan et `nft -c` sur le `nftables.conf` du routeur.
Le script sort en erreur (code ≠ 0) dès qu'un contrôle échoue : c'est l'étape « vérification » de la future CI.

## Prouver que les composants marchent (sans VM)

| Composant | Preuve | Ce qui est montré |
|---|---|---|
| Keycloak + MFA | `ansible/tests/preuve-keycloak.sh` | inscription avec plaque, TOTP imposé, mot de passe seul refusé, jeton avec plaque + rôle |

## Contenu

- `playbooks/site.yml` : enchaîne routeur, réseau, Docker, Kafka, Keycloak
- `playbooks/keycloak.yml` : Docker + Keycloak sur `prk-iam-01` uniquement (se lance seul)
- `roles/router` : routage IPv4 + NAT (nftables) sur `prk-routage-01`
- `roles/network` : Netplan de chaque VM (généré depuis les variables)
- `roles/docker` : installation de Docker (pour les services qui en ont besoin ; pas Kafka)
- `roles/kafka` : Kafka natif (Java, archive officielle, service systemd, KRaft) sur le groupe `data`
- `roles/keycloak` : Keycloak, realm `sirius-parking` avec MFA TOTP obligatoire, sur le groupe `keycloak`
