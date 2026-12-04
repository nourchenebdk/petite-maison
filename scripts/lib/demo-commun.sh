#!/usr/bin/env bash
# Fonctions communes aux scripts de démo (DRY) : à sourcer, pas à exécuter.
#   source "$(dirname "$0")/lib/demo-commun.sh"
# Charge .env (mots de passe des comptes de démo, jamais en dur) et passe par nginx en HTTPS,
# comme un vrai client. Compatible Git Bash (Windows).
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
set -a; source .env; set +a

BASE="https://${APP_HOST:-localhost}"
CORPS_TMP="$(mktemp)"; ENTETES_TMP="$(mktemp)"
trap 'rm -f "$CORPS_TMP" "$ENTETES_TMP"' EXIT

etape() { printf '\n\033[1m== %s\033[0m\n' "$*"; }
ok()    { printf '   \033[32mOK\033[0m %s\n' "$*"; }
echec() { printf '   \033[31mECHEC\033[0m %s\n' "$*"; exit 1; }

# Jeton d'accès via le client pme-tests (direct grant). Le mot de passe passe par stdin,
# pas par la ligne de commande (invisible dans la liste des processus).
jeton() {
  local utilisateur="$1" mot_de_passe="$2" reponse
  reponse="$(printf '%s' "$mot_de_passe" | curl -sk -X POST \
    "$BASE/auth/realms/petitemaison/protocol/openid-connect/token" \
    -d grant_type=password -d client_id=pme-tests \
    --data-urlencode "username=$utilisateur" --data-urlencode "password@-")"
  sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p' <<<"$reponse"
}

# exiger_jeton JETON UTILISATEUR : arrête la démo si Keycloak n'a pas délivré de jeton
exiger_jeton() {
  [[ -n "$1" ]] || echec "pas de jeton pour $2 (comptes créés ? ./scripts/create-demo-users.sh)"
}

# appel METHODE CHEMIN [JETON] [CORPS_JSON] : remplit CODE (statut HTTP) et CORPS.
# Le corps passe par stdin (--data-binary @-) : sous Git Bash, un argument accentué serait
# transcodé dans la page de code Windows et ne serait plus de l'UTF-8 valide.
appel() {
  local methode="$1" chemin="$2" jeton="${3:-}" corps="${4:-}"
  local args=(-sk -X "$methode" -o "$CORPS_TMP" -D "$ENTETES_TMP" -w '%{http_code}')
  [[ -n "$jeton" ]] && args+=(-H "Authorization: Bearer $jeton")
  [[ -n "$corps" ]] && args+=(-H 'Content-Type: application/json; charset=utf-8' --data-binary @-)
  CODE="$(printf '%s' "$corps" | curl "${args[@]}" "$BASE$chemin")"
  CORPS="$(cat "$CORPS_TMP")"
}

attendu() { # attendu CODE_ATTENDU LIBELLE
  [[ "$CODE" == "$1" ]] && ok "$2 -> HTTP $CODE" || echec "$2 : HTTP $CODE au lieu de $1 : $CORPS"
}
