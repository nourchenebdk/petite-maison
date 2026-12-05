#!/usr/bin/env bash
# DAST : OWASP ZAP contre la plateforme démarrée, à travers nginx en HTTPS (même script en local et en CI).
#
#   ./scripts/zap-scan.sh        (stack démarrée + ./scripts/create-demo-users.sh)
#
# 1. baseline (passif) : page de connexion Keycloak, la seule page HTML servie tant que le front
#    n'existe pas (en-têtes de sécurité, cookies, divulgation d'informations) ;
# 2. scan de l'API (actif) : routes décrites dans docs/api/openapi.yaml, authentifié avec le jeton
#    de nourchene (client pme-tests, rôle membre). Rythme limité sous le rate limiting de nginx.
# Rapports : rapports/zap/{baseline,api}.{html,json}. Seuil bloquant : au moins une alerte de risque
# élevé (riskcode 3) -> code de sortie 1. ZAP tourne dans son image officielle, figée par empreinte.
set -euo pipefail
source "$(dirname "$0")/lib/demo-commun.sh"   # cd à la racine, charge .env, fonction jeton()

ZAP_IMAGE="ghcr.io/zaproxy/zaproxy:2.17.1@sha256:d0fa70b1d435b883ed66ab97f8b50a5406dc75e9fbaeef80a8884293c8f9437c"

# Linux (CI) : ZAP sur le réseau de l'hôte, cible https://localhost.
# Docker Desktop (Windows) : "localhost" dans le conteneur n'est pas l'hôte -> host.docker.internal.
reseau=(--network host); cible="https://localhost"; racine="$PWD"
if pwd -W >/dev/null 2>&1; then
  reseau=(); cible="https://host.docker.internal"; racine="$(pwd -W)"; export MSYS_NO_PATHCONV=1
fi

dossier=rapports/zap
mkdir -p "$dossier" && chmod 777 "$dossier"   # l'image ZAP écrit en tant qu'utilisateur zap (uid 1000)
cp docs/api/openapi.yaml "$dossier/openapi.yaml"
zap() { docker run --rm "${reseau[@]}" -v "$racine/$dossier:/zap/wrk:rw" "$@"; }

# Codes de sortie des scripts ZAP : 0 OK, 1 alerte FAIL, 2 alerte WARN, 3 erreur du scan.
# Seule l'erreur arrête ici : le seuil (risque élevé) est appliqué plus bas sur le rapport JSON.
lancer() { local code=0; zap "$@" || code=$?; [[ $code -lt 3 ]] || echec "ZAP s'est arrêté en erreur ($code)"; }

etape "1. ZAP baseline : page de connexion Keycloak"
connexion="$cible/auth/realms/petitemaison/protocol/openid-connect/auth?client_id=pme-front&response_type=code&scope=openid&redirect_uri=https%3A%2F%2Flocalhost%2F&code_challenge_method=S256&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
lancer "$ZAP_IMAGE" zap-baseline.py -t "$connexion" -r baseline.html -J baseline.json -I

etape "2. ZAP API : routes de docs/api/openapi.yaml, authentifié (nourchene, membre)"
ZAP_AUTH_HEADER_VALUE="Bearer $(jeton nourchene "$DEMO_MEMBRE_PASSWORD")"
[[ "$ZAP_AUTH_HEADER_VALUE" != "Bearer " ]] || echec "pas de jeton pour nourchene (./scripts/create-demo-users.sh ?)"
export ZAP_AUTH_HEADER_VALUE   # passé par l'environnement, jamais en argument
# 1 requête à la fois, 100 ms d'écart : sous la limite nginx de l'API (20 req/s), pour tester
# l'application plutôt que de collectionner des 429 ; durée bornée (le jeton vit 15 min)
lancer -e ZAP_AUTH_HEADER_VALUE -e ZAP_AUTH_HEADER=Authorization \
  "$ZAP_IMAGE" zap-api-scan.py -t /zap/wrk/openapi.yaml -f openapi -O "$cible" \
  -r api.html -J api.json -I \
  -z "-config scanner.threadPerHost=1 -config scanner.delayInMs=100 -config scanner.maxScanDurationInMins=10"

etape "3. Synthèse (seuil bloquant : risque élevé)"
eleves=0
for rapport in baseline api; do
  json="$dossier/$rapport.json"
  [[ -f "$json" ]] || echec "rapport $json absent"
  # "|| true" : grep sans résultat (0 alerte) sort en code 1, ce qui arrêterait le script (pipefail)
  compter() { grep -oE "\"riskcode\": ?\"$1\"" "$json" | wc -l | tr -d ' ' || true; }
  printf '   %-9s élevé %s | moyen %s | faible %s | info %s  (alertes distinctes)\n' \
    "$rapport" "$(compter 3)" "$(compter 2)" "$(compter 1)" "$(compter 0)"
  eleves=$(( eleves + $(compter 3) ))
done
echo "   rapports HTML : $dossier/baseline.html, $dossier/api.html"
[[ $eleves -eq 0 ]] && ok "aucune alerte de risque élevé" || echec "$eleves alerte(s) de risque élevé"
