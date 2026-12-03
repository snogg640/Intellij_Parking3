#!/usr/bin/env python3
"""Preuve que Keycloak impose le MFA (mot de passe + TOTP) dans le realm sirius-parking.

Rejoue le parcours navigateur de l'application (client public sirius-app,
code d'autorisation + PKCE), sans aucune dépendance (bibliothèque standard).
Lancé par tests/preuve-keycloak.sh contre un Keycloak de test, jamais contre la VM.

  1. Inscription : plaque mal formée refusée, plaque valide acceptée, puis
     enrôlement TOTP imposé (secret compatible Google Authenticator) ; le jeton
     contient la plaque et le rôle abonne.
  2. Connexion suivante : mot de passe seul -> Keycloak demande le code, pas de
     jeton ; code faux refusé ; bon code -> jeton.
  3. Contournement par le mot de passe seul (grant "password") refusé.
  4. Compte créé par un administrateur, sans action requise : l'enrôlement TOTP
     est quand même imposé à la première connexion.

Variables : KC_URL, KC_ADMIN, KC_ADMIN_PASSWORD (compte admin du conteneur de test).
"""
import base64
import hashlib
import hmac
import http.cookiejar
import json
import os
import secrets
import struct
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from html.parser import HTMLParser

KC = os.environ.get("KC_URL", "http://keycloak:8080").rstrip("/")
REALM = "sirius-parking"
CLIENT = "sirius-app"
REDIRECT = "http://localhost:3000/callback"   # doit correspondre à keycloak_app_redirect_uris
MDP = "Preuve-Sirius-2026!"                     # compte jetable du Keycloak de test
echecs = []


def verifier(condition, message):
    print(("OK     " if condition else "ÉCHEC  ") + message)
    if not condition:
        echecs.append(message)
    return condition


# --- TOTP (RFC 6238), comme Google Authenticator --------------------------------
def code_totp(secret, decalage=0):
    compteur = int(time.time() // 30) + decalage
    mac = hmac.new(secret.encode(), struct.pack(">Q", compteur), hashlib.sha1).digest()
    o = mac[-1] & 0x0F
    return str((struct.unpack(">I", mac[o:o + 4])[0] & 0x7FFFFFFF) % 1_000_000).zfill(6)


def attendre_periode_suivante():
    """Un code TOTP ne sert qu'une fois (otpPolicyCodeReusable=false)."""
    time.sleep(30 - time.time() % 30 + 1)


# --- Mini navigateur : cookies, pas de redirection automatique ----------------
class _SansRedirection(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


class Page(HTMLParser):
    """Formulaires (id -> action + champs cachés) et liens d'une page HTML."""

    def __init__(self, html):
        super().__init__()
        self.texte, self.formulaires, self.liens, self._courant = html, {}, [], None
        self.feed(html)

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag == "form":
            self._courant = a.get("id") or "form%d" % len(self.formulaires)
            self.formulaires[self._courant] = {"action": a.get("action"), "champs": {}}
        elif tag == "input" and self._courant and a.get("type") == "hidden" and a.get("name"):
            self.formulaires[self._courant]["champs"][a["name"]] = a.get("value") or ""
        elif tag == "a" and a.get("href"):
            self.liens.append(a["href"])

    def handle_endtag(self, tag):
        if tag == "form":
            self._courant = None


class _PolitiqueCookies(http.cookiejar.DefaultCookiePolicy):
    """Comme un navigateur : http://localhost et 127.0.0.1 sont des « contextes sûrs ».
    Keycloak y pose des cookies Secure, qu'il faut donc renvoyer même en http
    (cas du tunnel SSH vers la VM)."""

    def return_ok_secure(self, cookie, request):
        hote = urllib.parse.urlparse(request.get_full_url()).hostname
        return hote in ("localhost", "127.0.0.1", "::1") or super().return_ok_secure(cookie, request)


class Navigateur:
    def __init__(self):
        cookies = http.cookiejar.CookieJar(policy=_PolitiqueCookies())
        self._ouvreur = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(cookies), _SansRedirection())

    def _requete(self, url, donnees=None):
        corps = urllib.parse.urlencode(donnees).encode() if donnees is not None else None
        try:
            r = self._ouvreur.open(urllib.request.Request(url, data=corps), timeout=30)
            return r.status, r.headers, r.read().decode()
        except urllib.error.HTTPError as e:
            return e.code, e.headers, e.read().decode(errors="replace")

    def aller(self, url, donnees=None):
        """Suit les redirections internes à Keycloak ; s'arrête sur le retour vers l'appli.
        Renvoie (page, code) : code d'autorisation si Keycloak a rendu la main à l'appli."""
        statut, entetes, corps = self._requete(url, donnees)
        for _ in range(10):
            if statut not in (301, 302, 303):
                return Page(corps), None
            cible = urllib.parse.urljoin(url, entetes["Location"])
            if cible.startswith(REDIRECT):
                q = urllib.parse.parse_qs(urllib.parse.urlparse(cible).query)
                return None, q.get("code", [None])[0]
            url = cible
            statut, entetes, corps = self._requete(url)
        raise RuntimeError("trop de redirections")

    def soumettre(self, page, id_formulaire, champs):
        f = page.formulaires[id_formulaire]
        return self.aller(urllib.parse.urljoin(KC, f["action"]), {**f["champs"], **champs})


def appel_json(url, donnees=None, jeton=None, methode=None):
    entetes = {"Authorization": "Bearer " + jeton} if jeton else {}
    corps = None
    if isinstance(donnees, dict) and jeton:
        corps, entetes["Content-Type"] = json.dumps(donnees).encode(), "application/json"
    elif donnees is not None:
        corps = urllib.parse.urlencode(donnees).encode()
    req = urllib.request.Request(url, data=corps, headers=entetes, method=methode)
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            texte = r.read().decode()
            return r.status, json.loads(texte) if texte else None
    except urllib.error.HTTPError as e:
        texte = e.read().decode(errors="replace")
        try:
            return e.code, json.loads(texte)
        except ValueError:
            return e.code, texte


# --- OIDC : début de connexion (PKCE) et échange du code ------------------------
def debut_connexion(nav):
    verifieur = secrets.token_urlsafe(48)
    defi = base64.urlsafe_b64encode(hashlib.sha256(verifieur.encode()).digest()).rstrip(b"=").decode()
    url = "%s/realms/%s/protocol/openid-connect/auth?%s" % (KC, REALM, urllib.parse.urlencode({
        "client_id": CLIENT, "redirect_uri": REDIRECT, "response_type": "code", "scope": "openid",
        "state": secrets.token_urlsafe(8), "code_challenge": defi, "code_challenge_method": "S256"}))
    page, _ = nav.aller(url)
    return page, verifieur


def echanger_code(code, verifieur):
    statut, rep = appel_json("%s/realms/%s/protocol/openid-connect/token" % (KC, REALM), {
        "grant_type": "authorization_code", "code": code, "redirect_uri": REDIRECT,
        "client_id": CLIENT, "code_verifier": verifieur})
    if statut != 200:
        return None
    charge = rep["access_token"].split(".")[1]
    return json.loads(base64.urlsafe_b64decode(charge + "=" * (-len(charge) % 4)))


def attendre_keycloak():
    url = "%s/realms/%s/.well-known/openid-configuration" % (KC, REALM)
    for _ in range(90):
        try:
            with urllib.request.urlopen(url, timeout=5) as r:
                if r.status == 200:
                    return True
        except (urllib.error.URLError, OSError):
            pass
        time.sleep(2)
    return False


def connexion_mot_de_passe(nav, identifiant):
    page, verifieur = debut_connexion(nav)
    page, code = nav.soumettre(page, "kc-form-login", {"username": identifiant, "password": MDP})
    return page, code, verifieur


def identite(nom):
    return {"username": nom, "email": nom + "@exemple.test", "firstName": "Camille",
            "lastName": "Test", "password": MDP, "password-confirm": MDP}


def formulaire_inscription(nav):
    page, verifieur = debut_connexion(nav)
    lien = next((l for l in page.liens if "login-actions/registration" in l), None)
    if not verifier(lien is not None, "la page de connexion propose l'inscription"):
        raise RuntimeError("pas de lien d'inscription")
    page, _ = nav.aller(urllib.parse.urljoin(KC, lien))
    return page, verifieur


def inscrire(nav, page, nom, plaque):
    return nav.soumettre(page, "kc-register-form", {**identite(nom), "plaque": plaque})


def scenario_plaque_invalide(suffixe):
    nav = Navigateur()
    page, _ = formulaire_inscription(nav)
    page, code = inscrire(nav, page, "plaque-ko-" + suffixe, "1234")
    verifier(code is None and page is not None and "kc-register-form" in page.formulaires
             and "Plaque attendue au format" in page.texte, "plaque mal formée (1234) refusée")


def scenario_inscription(suffixe):
    """Renvoie (identifiant, secret TOTP ou None)."""
    nav = Navigateur()
    page, verifieur = formulaire_inscription(nav)
    nom = "abonne-" + suffixe
    page, code = inscrire(nav, page, nom, "AB-123-CD")
    totp = page.formulaires.get("kc-totp-settings-form") if page else None
    if not verifier(code is None and totp is not None,
                    "plaque AB-123-CD acceptée, puis enrôlement TOTP imposé avant tout jeton"):
        return nom, None
    secret = totp["champs"]["totpSecret"]
    print("       secret à scanner dans Google Authenticator : %s"
          % base64.b32encode(secret.encode()).decode().rstrip("="))
    page, code = nav.soumettre(page, "kc-totp-settings-form",
                              {"totp": code_totp(secret), "userLabel": "Google Authenticator"})
    jeton = echanger_code(code, verifieur) if code else None
    if verifier(jeton is not None, "code TOTP valide : Keycloak rend la main à l'appli, jeton obtenu"):
        verifier(jeton.get("plaque") == "AB-123-CD", "le jeton contient la plaque (claim plaque)")
        verifier("abonne" in jeton.get("realm_access", {}).get("roles", []),
                 "le jeton contient le rôle abonne")
    return nom, secret


def scenario_connexion(nom, secret):
    if secret:
        attendre_periode_suivante()
    nav = Navigateur()
    page, code, verifieur = connexion_mot_de_passe(nav, nom)
    verifier(code is None and page is not None and "kc-otp-login-form" in page.formulaires,
             "mot de passe seul : pas de jeton, Keycloak demande le code TOTP")
    if not verifier(secret is not None and page is not None and "kc-otp-login-form" in page.formulaires,
                    "contrôles du code TOTP exécutables (enrôlement réussi au scénario 1)"):
        return
    faux = "000000" if code_totp(secret) != "000000" else "111111"
    page, code = nav.soumettre(page, "kc-otp-login-form", {"otp": faux})
    verifier(code is None and page is not None and "kc-otp-login-form" in page.formulaires,
             "code TOTP faux (%s) refusé" % faux)
    page, code = nav.soumettre(page, "kc-otp-login-form", {"otp": code_totp(secret)})
    verifier(code is not None and echanger_code(code, verifieur) is not None,
             "bon code TOTP : jeton obtenu")


def scenario_grant_password(nom):
    statut, rep = appel_json("%s/realms/%s/protocol/openid-connect/token" % (KC, REALM), {
        "grant_type": "password", "client_id": CLIENT, "username": nom, "password": MDP})
    verifier(statut in (400, 401) and isinstance(rep, dict) and rep.get("error") == "unauthorized_client",
             "grant password refusé sur sirius-app (%s %s)"
             % (statut, rep.get("error") if isinstance(rep, dict) else rep))


def jeton_admin():
    statut, rep = appel_json("%s/realms/master/protocol/openid-connect/token" % KC, {
        "grant_type": "password", "client_id": "admin-cli",
        "username": os.environ["KC_ADMIN"], "password": os.environ["KC_ADMIN_PASSWORD"]})
    return rep["access_token"] if statut == 200 else None


def scenario_compte_admin(suffixe):
    admin = jeton_admin()
    if not verifier(admin is not None, "jeton administrateur (realm master)"):
        return
    nom = "cree-par-admin-" + suffixe
    statut, _ = appel_json("%s/admin/realms/%s/users" % (KC, REALM), {
        "username": nom, "email": nom + "@exemple.test", "firstName": "Dominique",
        "lastName": "Test", "enabled": True, "requiredActions": [],
        "attributes": {"plaque": ["EF-456-GH"]},
        "credentials": [{"type": "password", "value": MDP, "temporary": False}]}, jeton=admin)
    verifier(statut == 201, "compte créé par l'API d'administration, sans action requise")
    page, code, _ = connexion_mot_de_passe(Navigateur(), nom)
    verifier(code is None and page is not None and "kc-totp-settings-form" in page.formulaires,
             "première connexion : enrôlement TOTP imposé quand même")


def nettoyer(noms):
    """Supprime les comptes de test créés par la preuve (utile contre la vraie VM)."""
    admin = jeton_admin()
    if admin is None:
        print("       nettoyage impossible (pas de jeton administrateur)")
        return
    supprimes = 0
    for nom in noms:
        _, trouves = appel_json("%s/admin/realms/%s/users?%s" % (KC, REALM, urllib.parse.urlencode(
            {"username": nom, "exact": "true"})), jeton=admin)
        for utilisateur in trouves or []:
            statut, _ = appel_json("%s/admin/realms/%s/users/%s" % (KC, REALM, utilisateur["id"]),
                                   jeton=admin, methode="DELETE")
            supprimes += statut == 204
    print("       %d compte(s) de test supprimé(s) : %s" % (supprimes, ", ".join(noms)))


def scenario(titre, fonction, *args):
    """Chaque scénario est indépendant : une erreur compte comme un échec, on continue."""
    print("\n== %s ==" % titre)
    try:
        return fonction(*args)
    except Exception as e:  # pylint: disable=broad-except
        verifier(False, "scénario interrompu : %s: %s" % (type(e).__name__, e))
        return None


def main():
    if not verifier(attendre_keycloak(), "Keycloak répond, realm %s publié" % REALM):
        return 1
    suffixe = secrets.token_hex(3)
    scenario("1a. Inscription avec une plaque mal formée", scenario_plaque_invalide, suffixe)
    resultat = scenario("1b. Inscription depuis l'application", scenario_inscription, suffixe)
    nom, secret = resultat if resultat else ("abonne-" + suffixe, None)
    scenario("2. Connexion suivante (nouvelle session)", scenario_connexion, nom, secret)
    scenario("3. Contournement par le mot de passe seul", scenario_grant_password, nom)
    scenario("4. Compte créé par un administrateur", scenario_compte_admin, suffixe)
    print("\n== Nettoyage ==")
    try:
        nettoyer(["abonne-" + suffixe, "cree-par-admin-" + suffixe, "plaque-ko-" + suffixe])
    except Exception as e:  # pylint: disable=broad-except
        print("       nettoyage interrompu : %s: %s" % (type(e).__name__, e))

    print("\n%s" % ("PREUVE OK : le MFA est obligatoire" if not echecs
                    else "PREUVE EN ÉCHEC : %d contrôle(s)" % len(echecs)))
    return 1 if echecs else 0


if __name__ == "__main__":
    sys.exit(main())
