# Plan d'adressage : Parking connecté

Nommage : `prk-<rôle>-<nn>` (nom de la VM vSphere = hostname).
DNS : `172.31.251.249` (école). Aucun mot de passe dans ce dépôt.

## Réseaux (VLAN)

| VLAN | Groupe de ports vCenter | Sous-réseau | Passerelle | Usage |
|---|---|---|---|---|
| 84 | SIRIUS-PARKING-DMZ | 10.10.10.0/24 | 10.10.10.1 | Entrée (reverse proxy, MQTT) |
| 85 | SIRIUS-PARKING-SERVICES | 10.10.20.0/24 | 10.10.20.1 | Microservices + bases |
| 86 | SIRIUS-PARKING-DATA | 10.10.30.0/24 | 10.10.30.1 | Kafka, lake, Spark, Grafana |
| 87 | SIRIUS-PARKING-ADMIN | 10.10.99.0/24 | 10.10.99.1 | CI/CD, registre, simulateur |
| (école) | LAN | 172.31.248.0/21 | 172.31.251.249 | WAN du routeur |

## Routeur central : `prk-routage-01`

| Interface | Réseau vCenter | IP |
|---|---|---|
| ens160 | LAN (école) | DHCP (172.31.252.32/21) |
| ens161 | SIRIUS-PARKING-DMZ | 10.10.10.1/24 |
| ens192 | SIRIUS-PARKING-SERVICES | 10.10.20.1/24 |
| ens224 | SIRIUS-PARKING-DATA | 10.10.30.1/24 |
| ens256 | SIRIUS-PARKING-ADMIN | 10.10.99.1/24 |

Routage IPv4 activé (`net.ipv4.ip_forward=1`) et NAT (masquerade) vers l'école sur `ens160`.

## Machines

| Nom | VLAN | IP | Passerelle | Rôle |
|---|---|---|---|---|
| prk-gw-01 | 84 | 10.10.10.10/24 | 10.10.10.1 | Nginx, Mosquitto |
| prk-iam-01 | 85 | 10.10.20.11/24 | 10.10.20.1 | Keycloak |
| prk-resa-01 | 85 | 10.10.20.12/24 | 10.10.20.1 | Réservation |
| prk-places-01 | 85 | 10.10.20.13/24 | 10.10.20.1 | Places |
| prk-notif-01 | 85 | 10.10.20.14/24 | 10.10.20.1 | Notification |
| prk-route-01 | 85 | 10.10.20.15/24 | 10.10.20.1 | Itinéraire |
| prk-sensors-01 | 85 | 10.10.20.16/24 | 10.10.20.1 | Capteurs |
| prk-data-01 | 86 | 10.10.30.10/24 | 10.10.30.1 | Kafka, MinIO, Spark, MySQL analytics, Grafana |
| prk-ci-01 | 87 | 10.10.99.10/24 | 10.10.99.1 | Jenkins, registre d'images, simulateur |

Les configurations réseau de chaque machine sont dans `infra/network/<nom>/`.
