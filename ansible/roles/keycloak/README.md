# Rôle `keycloak` : authentification + MFA (prk-iam-01)

Keycloak gère les comptes de l'application Sirius Parking. Le realm `sirius-parking` impose
le **mot de passe + un code TOTP** (Google Authenticator) à chaque connexion à l'application.
Le TOTP n'intervient jamais à la borne : à l'entrée du parking, c'est le QR code et la plaque qui sont vérifiés.

## Ce que contient le realm (`templates/realm-sirius-parking.json.j2`)

| Élément | Réglage |
|---|---|
| Connexion (flux `navigateur-mfa`) | session existante, sinon mot de passe **et** code TOTP, tous deux obligatoires |
| Enrôlement TOTP | action `CONFIGURE_TOTP` imposée à tout nouveau compte (inscription ou création par un admin) |
| TOTP | HmacSHA1, 6 chiffres, 30 s (compatible Google Authenticator), un code ne sert qu'une fois |
| Inscription | ouverte depuis l'application ; plaque obligatoire au format `AB-123-CD` (attribut `plaque`) |
| Rôles | `abonne` (donné à tout nouveau compte), `gestionnaire` |
| Client `sirius-app` | client public, code d'autorisation + PKCE S256, **grant password désactivé** (pas de contournement du TOTP) ; le jeton contient `plaque` et les rôles |
| Mots de passe | 12 caractères minimum, différents de l'identifiant et de l'e-mail |
| Force brute | blocage temporaire après 5 échecs (mot de passe ou code TOTP), jusqu'à 15 min |

La liste `requiredActions` reprend toutes les actions par défaut de Keycloak 26.8. Si on n'en
listait qu'une, Keycloak ne créerait pas les autres (mot de passe temporaire, mise à jour du profil…).

## Mémoire

prk-iam-01 n'a que 1 Go de RAM, et le cluster de l'école est presque plein. Le conteneur est plafonné
à `keycloak_memoire_max` (600 Mo) : la JVM s'adapte à cette limite, et un dépassement ne touche que
le conteneur, jamais le système de la VM. Mesuré : pic à 580 Mo, preuve MFA complète OK.
La preuve locale tourne avec la même limite.

## Pourquoi Docker

- Image **officielle** du projet Keycloak (`quay.io/keycloak/keycloak`), avec une version fixée dans `defaults/main.yml`.
- C'est **la même image** qui tourne dans la preuve locale et sur la VM : ce qui est prouvé est ce qui est déployé.
- Pas de Java à installer ni à maintenir sur la VM. Une mise à jour revient à changer de tag.

## Prouver que ça marche (sans VM)

```
ansible/tests/preuve-keycloak.sh
```

Le script génère le realm avec la tâche Ansible du rôle, démarre l'image dans Docker et
rejoue le parcours de l'application (`tests/preuve_keycloak.py`) :
1. une plaque mal formée est refusée ;
2. à l'inscription, l'enrôlement TOTP est imposé et le jeton obtenu contient la plaque et le rôle `abonne` ;
3. avec le mot de passe seul, aucun jeton n'est délivré : un code faux est refusé, le bon code passe ;
4. le grant password est refusé ;
5. pour un compte créé par un admin, le TOTP est quand même imposé.

Le script sort en erreur si un contrôle échoue (vérifié en désactivant le TOTP dans le realm : 5 contrôles en échec).

## Déployer sur prk-iam-01

Seul ce playbook est lancé. Il installe Docker puis Keycloak sur prk-iam-01 et ne touche à rien d'autre.

```
cd ansible
export SIRIUS_SSH_USER=<utilisateur> SIRIUS_ROUTER_WAN_IP=<IP WAN du routeur>
export SIRIUS_KEYCLOAK_ADMIN_PASSWORD=<mot de passe admin, 12 caractères min.>   # jamais dans Git
ansible-playbook playbooks/keycloak.yml --check --diff   # simulation
ansible-playbook playbooks/keycloak.yml
```

**Depuis Windows (sans WSL)**, Ansible tourne dans le conteneur d'outils, avec la clé SSH du poste
(`~/.ssh/sirius_parking_ed25519`, déjà installée sur le routeur et sur prk-iam-01). Dans PowerShell, à la racine du dépôt :

```powershell
docker run --rm -it -v "${PWD}:/src:ro" -v "$HOME\.ssh:/cles:ro" -v "${PWD}\sessions:/journal" `
  -e SIRIUS_SSH_USER=toto -e SIRIUS_ROUTER_WAN_IP=172.31.252.32 `
  prk-ansible-verif bash /src/ansible/outils/conteneur-ansible.sh playbooks/keycloak.yml --check --diff
```

Le script demande le mot de passe sudo du compte SSH, puis celui à créer pour l'admin Keycloak.
Pour l'installation réelle, relancer la même commande sans `--check --diff`.

Le rôle attend que Keycloak réponde (`/health/ready`), puis vérifie que le realm est publié.
Console d'administration : `http://10.10.20.11:8080/admin/`, avec le compte `admin-sirius`.
Ce compte est **temporaire** pour Keycloak : créer un vrai compte administrateur, puis supprimer celui-ci.

## Retour arrière (sur prk-iam-01)

```
sudo docker rm -f keycloak
sudo docker volume rm keycloak-data      # efface les comptes créés
sudo rm -rf /opt/sirius/keycloak
```

## Limites connues (dans le backlog)

- **Base H2 (`dev-file`)** dans le volume `keycloak-data` : convient au prototype, pas à la production (prévoir PostgreSQL).
- **HTTP sur le port 8080, sans TLS** : le TLS est prévu sur le reverse proxy de prk-gw-01 (P-1, S-1), avec ensuite `KC_HOSTNAME` fixé à l'URL publique.
  D'ici là, la console d'administration est joignable depuis tous les VLAN, car le routeur ne filtre rien (N-1).
- **Import une seule fois** : `--import-realm` ignore un realm déjà présent. Une modification du modèle ne s'applique donc pas à un Keycloak déjà déployé.
- **Pas de serveur mail** : pas de vérification d'e-mail ni de mot de passe oublié. Un téléphone perdu oblige un admin à réinitialiser le TOTP.
- `keycloak_app_redirect_uris` vaut `http://localhost:3000/*` en attendant l'URL publique de l'application.
