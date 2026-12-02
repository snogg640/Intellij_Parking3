# Ansible (à titre indicatif)

Ces fichiers **décrivent** l'infrastructure ; ils n'ont pas été appliqués : les VM ont été configurées à la main.

## Principe : aucune valeur en dur dans les rôles

| Où | Quoi |
|---|---|
| `group_vars/all.yml` | VLAN (id, sous-réseau, interface du routeur), DNS, versions |
| `inventory/hosts.yml` | Les machines : nom, VLAN, numéro d'hôte, services |
| `roles/*/templates` | Modèles Jinja2 : IP, passerelle, interfaces sont **calculées** depuis les variables |

Changer un VLAN, un DNS ou le nom d'une VM = modifier une seule variable.
L'IP d'une VM = `préfixe du VLAN` + `host_id` (ex. services + 11 → `10.10.20.11`).

## Variables d'environnement (rien de sensible dans Git)

```
export SIRIUS_SSH_USER=<utilisateur>
export SIRIUS_ROUTER_WAN_IP=<IP du routeur sur le réseau de l'école>
```

## Utilisation (simulation sans rien modifier)

```
cd ansible
ansible-galaxy collection install -r requirements.yml
ansible-inventory --graph
ansible-playbook playbooks/site.yml --syntax-check
ansible-playbook playbooks/site.yml --check --diff
```

## Contenu

- `playbooks/site.yml` : enchaîne routeur, réseau, Docker, Kafka
- `roles/router` : routage IPv4 + NAT (nftables) sur `prk-routage-01`
- `roles/network` : Netplan de chaque VM (généré depuis les variables)
- `roles/docker` : installation de Docker (pour les services qui en ont besoin ; pas Kafka)
- `roles/kafka` : Kafka natif (Java, archive officielle, service systemd, KRaft) sur le groupe `data`
