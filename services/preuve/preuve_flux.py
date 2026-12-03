#!/usr/bin/env python3
"""Preuve de bout en bout du cas d'usage sécurité de Sirius Parking.

Joue l'histoire complète, sans dépendance (bibliothèque standard) :
  1. Alice et Bob s'inscrivent depuis l'application (plaque + Google Authenticator) et se
     connectent (mot de passe + code TOTP) : MFA de la preuve Keycloak.
  2. Alice réserve une place (l'abonné vient du jeton, pas de la requête).
  3. QR refusé tant que la réservation n'est pas payée ; Alice paie (paiement simulé).
  4. Alice obtient un QR d'accès (2 min, usage unique).
  5. La borne s'authentifie (compte machine « borne ») et demande le contrôle QR + plaque :
     entrée autorisée, puis toutes les attaques refusées (rejeu, mauvaise plaque, QR falsifié,
     QR expiré, QR pour la réservation d'un autre, abonné qui se fait passer pour la borne…).
  6. Sortie : la durée de stationnement part dans Kafka (topic acces).
Les comptes de test sont supprimés à la fin.

Variables : KC_URL, RESERVATION_URL, ACCES_URL, KC_ADMIN, KC_ADMIN_PASSWORD (pour lire le
secret de la borne et nettoyer), QR_DUREE_SECONDES (si <= 30 : on attend l'expiration d'un QR).
"""
import base64
import json
import os
import secrets
import sys
import time
import urllib.parse
from datetime import datetime, timedelta, timezone

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "ansible", "tests"))
import preuve_keycloak as pk  # noqa: E402  (mini-navigateur, TOTP, appels JSON, verifier)

KC = pk.KC
REALM = pk.REALM
RES = os.environ.get("RESERVATION_URL", "http://reservation:8082").rstrip("/")
ACC = os.environ.get("ACCES_URL", "http://acces:8083").rstrip("/")
QR_DUREE = int(os.environ.get("QR_DUREE_SECONDES", "120"))
verifier = pk.verifier


def titre(texte):
    print("\n== %s ==" % texte)


def info(texte):
    print("       " + texte)


def contenu_jwt(jeton):
    charge = jeton.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(charge + "=" * (-len(charge) % 4)))


def attendre(url, nom):
    for _ in range(90):
        try:
            if pk.appel_json(url)[0] == 200:
                return verifier(True, "%s répond" % nom)
        except OSError:
            pass
        time.sleep(2)
    return verifier(False, "%s répond" % nom)


# --- 1. Inscription + connexion MFA (parcours de l'application) ---------------------
def inscrire_et_connecter(nom, plaque):
    """Inscription depuis l'appli, enrôlement TOTP imposé, puis jeton (brut) de l'appli."""
    nav = pk.Navigateur()
    page, verifieur = pk.formulaire_inscription(nav)
    page, _ = pk.inscrire(nav, page, nom, plaque)
    totp = page.formulaires.get("kc-totp-settings-form") if page else None
    if not verifier(totp is not None, "%s : inscription (plaque %s) puis enrôlement TOTP imposé" % (nom, plaque)):
        return None
    secret = totp["champs"]["totpSecret"]
    page, code = nav.soumettre(page, "kc-totp-settings-form",
                              {"totp": pk.code_totp(secret), "userLabel": "Google Authenticator"})
    statut, rep = pk.appel_json("%s/realms/%s/protocol/openid-connect/token" % (KC, REALM), {
        "grant_type": "authorization_code", "code": code, "redirect_uri": pk.REDIRECT,
        "client_id": pk.CLIENT, "code_verifier": verifieur}) if code else (0, None)
    if not verifier(statut == 200, "%s : code TOTP accepté, jeton de l'application obtenu" % nom):
        return None
    jeton = rep["access_token"]
    c = contenu_jwt(jeton)
    verifier(c.get("plaque") == plaque and "abonne" in c.get("realm_access", {}).get("roles", [])
             and "sirius-api" in (c.get("aud") if isinstance(c.get("aud"), list) else [c.get("aud")]),
             "%s : jeton = plaque %s, rôle abonne, audience sirius-api" % (nom, c.get("plaque")))
    return jeton


# --- Appels aux services -------------------------------------------------------------
def reserver(jeton, place, corps_en_plus=None):
    maintenant = datetime.now(timezone.utc)
    corps = {"parkingId": "P1", "placeId": place,
             "startTime": (maintenant - timedelta(minutes=5)).isoformat().replace("+00:00", "Z"),
             "endTime": (maintenant + timedelta(hours=2)).isoformat().replace("+00:00", "Z")}
    corps.update(corps_en_plus or {})
    return pk.appel_json(RES + "/reservations", corps, jeton=jeton)


def demander_qr(jeton, rid):
    return pk.appel_json(ACC + "/acces/qr", {"reservationId": rid}, jeton=jeton)


def controler(jeton, qr, plaque, sens="ENTREE"):
    return pk.appel_json(ACC + "/acces/controle", {"qr": qr, "plaqueLue": plaque,
                                                   "borneId": "P1-" + sens.lower() + "-1", "sens": sens},
                         jeton=jeton)


def decision(rep):
    return (rep or {}).get("decision"), (rep or {}).get("raison")


def secret_client(admin, client_id):
    """Secret d'un compte machine, généré par Keycloak (lu avec un jeton administrateur)."""
    _, clients = pk.appel_json("%s/admin/realms/%s/clients?%s" % (KC, REALM, urllib.parse.urlencode(
        {"clientId": client_id})), jeton=admin)
    _, sec = pk.appel_json("%s/admin/realms/%s/clients/%s/client-secret" % (KC, REALM, clients[0]["id"]),
                           jeton=admin)
    return sec["value"]


def jeton_borne(secret):
    return pk.appel_json("%s/realms/%s/protocol/openid-connect/token" % (KC, REALM), {
        "grant_type": "client_credentials", "client_id": "borne", "client_secret": secret})


def main():
    titre("0. Les briques répondent")
    if not (verifier(pk.attendre_keycloak(), "Keycloak répond, realm %s publié" % REALM)
            and attendre(RES + "/actuator/health", "service Réservation")
            and attendre(ACC + "/actuator/health", "service Accès")):
        return 1
    suffixe = secrets.token_hex(3)
    alice, bob = "alice-" + suffixe, "bob-" + suffixe
    try:
        scenario(alice, bob)
    except Exception as e:  # pylint: disable=broad-except
        verifier(False, "scénario interrompu : %s: %s" % (type(e).__name__, e))
    finally:
        titre("Nettoyage")
        try:
            pk.nettoyer([alice, bob])
        except Exception as e:  # pylint: disable=broad-except
            info("nettoyage interrompu : %s: %s" % (type(e).__name__, e))
    return fin()


def scenario(alice, bob):
    titre("1. Inscription et connexion avec MFA (mot de passe + Google Authenticator)")
    j_alice = inscrire_et_connecter(alice, "AB-123-CD")
    j_bob = inscrire_et_connecter(bob, "EF-456-GH")
    if not (j_alice and j_bob):
        return
    sub_alice = contenu_jwt(j_alice)["sub"]

    titre("2. Réservation (service Réservation)")
    statut, _ = pk.appel_json(RES + "/reservations")
    verifier(statut == 401, "sans jeton : refusé (%s)" % statut)
    # Sur les VM, la base garde les réservations : une démo lancée moins de 2 h avant occupe
    # encore A12 (refus 409, chevauchement). On prend alors une autre place, sans échec.
    for place in ["A12"] + ["A%d" % (13 + secrets.randbelow(87)) for _ in range(6)]:
        statut, r = reserver(j_alice, place, {"userId": "victime"})
        if statut != 409:
            break
        info("place %s encore réservée par une démo précédente : on en prend une autre" % place)
    if not verifier(statut == 201 and r.get("userId") == sub_alice,
                    "Alice réserve la place %s : l'abonné vient du jeton, « userId: victime » est ignoré" % place):
        return
    rid = r["id"]
    info("réservation n°%s, statut %s" % (rid, r.get("status")))
    statut, _ = pk.appel_json("%s/reservations/%s" % (RES, rid), jeton=j_bob)
    verifier(statut == 404, "Bob ne voit pas la réservation d'Alice (%s)" % statut)

    titre("3. Paiement (simulé)")
    statut, rep = demander_qr(j_alice, rid)
    verifier(statut == 409, "QR refusé tant que ce n'est pas payé (%s : %s)" % (statut, (rep or {}).get("erreur")))
    statut, _ = pk.appel_json("%s/reservations/%s/paiement" % (RES, rid), jeton=j_bob, methode="POST")
    verifier(statut == 404, "Bob ne peut pas payer (ni voir) la réservation d'Alice (%s)" % statut)
    statut, r = pk.appel_json("%s/reservations/%s/paiement" % (RES, rid), jeton=j_alice, methode="POST")
    verifier(statut == 200 and r.get("status") == "PAID", "Alice paie : statut PAID")

    titre("4. QR d'accès (service Accès)")
    statut, _ = demander_qr(j_bob, rid)
    verifier(statut == 404, "Bob ne peut pas obtenir de QR pour la réservation d'Alice (%s)" % statut)
    statut, rep = demander_qr(j_alice, rid)
    if not verifier(statut == 200 and rep.get("qr"), "Alice obtient un QR signé (expire à %s)"
                    % (rep or {}).get("expireA")):
        return
    qr = rep["qr"]
    c = contenu_jwt(qr)
    info("contenu du QR : réservation %s, plaque %s, usage unique jti=%s…, valable %d s"
         % (c.get("rid"), c.get("plaque"), c.get("jti", "")[:8], c["exp"] - c["iat"]))

    titre("5. La borne s'authentifie (compte machine Keycloak « borne »)")
    admin = pk.jeton_admin()
    if not verifier(admin is not None, "secret de la borne lu par un administrateur (jamais affiché)"):
        return
    secret = secret_client(admin, "borne")
    statut, _ = jeton_borne("mauvais-secret")
    verifier(statut == 401, "borne avec un mauvais secret : refusée (%s)" % statut)
    statut, rep = jeton_borne(secret)
    if not verifier(statut == 200, "borne authentifiée (client credentials)"):
        return
    j_borne = rep["access_token"]
    verifier(contenu_jwt(j_borne).get("realm_access", {}).get("roles") == ["borne"],
             "jeton de la borne : rôle borne uniquement")

    titre("6. Contrôle à l'entrée : QR sur le téléphone + plaque lue par la caméra")
    statut, _ = pk.appel_json(ACC + "/acces/controle", {"qr": qr})
    verifier(statut == 401, "borne sans jeton : refusée (%s)" % statut)
    statut, _ = controler(j_alice, qr, "AB-123-CD")
    verifier(statut == 403, "abonné qui se fait passer pour une borne : refusé (%s)" % statut)
    statut, rep = controler(j_borne, qr, "ab 123 cd")
    verifier(decision(rep) == ("OUVERTURE", None), "QR + plaque AB-123-CD : OUVERTURE")

    titre("7. Attaques à la borne")
    _, rep = controler(j_borne, qr, "AB-123-CD")
    verifier(decision(rep) == ("REFUS", "QR déjà utilisé"), "même QR présenté une 2e fois : %s" % (decision(rep),))
    _, rep = demander_qr(j_alice, rid)
    qr2 = rep["qr"]
    _, rep = controler(j_borne, qr2, "ZZ-999-ZZ")
    verifier(decision(rep)[0] == "REFUS" and "Plaque" in (decision(rep)[1] or ""),
             "QR d'Alice sur une autre voiture (ZZ-999-ZZ) : %s" % (decision(rep),))
    _, rep = controler(j_borne, qr2, "AB-123-CD")
    verifier(decision(rep) == ("REFUS", "QR déjà utilisé"), "ce QR est brûlé, même avec la bonne plaque")
    _, rep = demander_qr(j_alice, rid)
    entete, charge, signature = rep["qr"].split(".")
    faux = contenu_jwt(rep["qr"])
    faux["rid"] = faux["rid"] + 1000
    faux_charge = base64.urlsafe_b64encode(json.dumps(faux).encode()).rstrip(b"=").decode()
    _, rep = controler(j_borne, "%s.%s.%s" % (entete, faux_charge, signature), "AB-123-CD")
    verifier(decision(rep)[0] == "REFUS" and "signature" in (decision(rep)[1] or ""),
             "QR modifié (autre réservation) : %s" % (decision(rep),))
    if QR_DUREE <= 30:
        _, rep = demander_qr(j_alice, rid)
        info("attente de l'expiration d'un QR (%d s)…" % (QR_DUREE + 1))
        time.sleep(QR_DUREE + 1)
        _, rep = controler(j_borne, rep["qr"], "AB-123-CD")
        verifier(decision(rep) == ("REFUS", "QR expiré"), "QR expiré : %s" % (decision(rep),))

    titre("8. Sortie : la durée part dans Kafka (KPI durée moyenne)")
    _, rep = demander_qr(j_alice, rid)
    _, rep = controler(j_borne, rep["qr"], "AB-123-CD", "SORTIE")
    verifier(decision(rep) == ("OUVERTURE", None), "QR + plaque à la sortie : OUVERTURE")
    print("RESERVATION_ID=%s" % rid)


def fin():
    print("\n%s" % ("PREUVE OK : le flux sécurité fonctionne de bout en bout" if not pk.echecs
                    else "PREUVE EN ÉCHEC : %d contrôle(s)" % len(pk.echecs)))
    return 1 if pk.echecs else 0


if __name__ == "__main__":
    if sys.argv[1:2] == ["--secret"]:
        # Utilisé par preuve-flux.sh pour donner son secret au service Accès (jamais écrit sur disque).
        pk.attendre_keycloak()
        print(secret_client(pk.jeton_admin(), sys.argv[2]))
        sys.exit(0)
    sys.exit(main())
