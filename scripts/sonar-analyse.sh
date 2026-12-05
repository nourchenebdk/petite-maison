#!/usr/bin/env bash
# Analyse SonarQube des services (même script en local et en CI : DRY).
#
#   ./scripts/sonar-analyse.sh [--sans-build] [service...]    (défaut : back-troc back-notif)
#
# 1. démarre SonarQube (profil Compose "qualite") si SONAR_URL n'est pas fourni, et attend qu'il soit UP ;
# 2. au premier lancement, remplace le mot de passe admin par défaut par SONAR_ADMIN_PASSWORD (.env) ;
# 3. crée ou met à jour la quality gate « Petite Maison » (seuils de docs/indicateurs.md), par défaut ;
# 4. crée un jeton d'analyse, révoqué à la fin du script ;
# 5. pour chaque service : ./mvnw verify (tests + JaCoCo), puis analyse avec attente du résultat de la
#    quality gate. Le script échoue si un build ou une quality gate échoue.
#
# --sans-build : n'exécute pas "verify" (la CI l'a déjà fait, le rapport JaCoCo est dans target/).
# Variables : SONAR_URL (défaut http://localhost:9000), SONAR_ADMIN_PASSWORD (lu dans .env en local).
# Prérequis : Java 21 (JAVA_HOME), Docker (local et tests d'intégration), curl.
set -euo pipefail
cd "$(dirname "$0")/.."

construire=verify
if [[ "${1:-}" == "--sans-build" ]]; then construire=""; shift; fi
services=("$@"); [[ ${#services[@]} -gt 0 ]] || services=(back-troc back-notif)

if [[ -z "${SONAR_ADMIN_PASSWORD:-}" && -f .env ]]; then set -a; source .env; set +a; fi
: "${SONAR_ADMIN_PASSWORD:?à définir (./scripts/init-local.sh génère .env)}"

if [[ -z "${SONAR_URL:-}" ]]; then
  SONAR_URL=http://localhost:9000
  echo "== Démarrage de SonarQube (profil qualite)"
  docker compose --profile qualite up -d sonarqube
fi

# api [options curl...] CHEMIN : appel authentifié. Les identifiants passent par stdin (-K -),
# jamais en argument (invisibles dans la liste des processus).
identifiants="admin:$SONAR_ADMIN_PASSWORD"
api() {
  local chemin="${*: -1}"
  printf 'user = "%s"\n' "$identifiants" | curl -sSf -K - "${@:1:$#-1}" "$SONAR_URL$chemin"
}

echo "== Attente de SonarQube ($SONAR_URL)"
for _ in $(seq 1 90); do
  [[ "$(curl -s "$SONAR_URL/api/system/status" || true)" == *'"status":"UP"'* ]] && break
  sleep 5
done
[[ "$(curl -s "$SONAR_URL/api/system/status")" == *'"status":"UP"'* ]] || { echo "SonarQube n'est pas UP"; exit 1; }

echo "== Compte admin"
if [[ "$(api /api/authentication/validate)" != *'"valid":true'* ]]; then
  identifiants="admin:admin"
  [[ "$(api /api/authentication/validate)" == *'"valid":true'* ]] \
    || { echo "Ni SONAR_ADMIN_PASSWORD ni le mot de passe par défaut ne fonctionnent"; exit 1; }
  # nouveau mot de passe dans la même configuration lue sur stdin que les identifiants
  printf 'user = "admin:admin"\ndata-urlencode = "password=%s"\n' "$SONAR_ADMIN_PASSWORD" \
    | curl -sSf -K - -X POST -d login=admin -d previousPassword=admin "$SONAR_URL/api/users/change_password"
  identifiants="admin:$SONAR_ADMIN_PASSWORD"
  echo "   mot de passe par défaut remplacé"
fi

# Quality gate sur TOUT le code (la gate « Sonar way » ne regarde que le nouveau code).
# Mode MQR (défaut de SonarQube 26) : notes A..E, A = 1. Seuils : docs/indicateurs.md.
GATE="Petite Maison"
echo "== Quality gate « $GATE »"
if ! api -G --data-urlencode "name=$GATE" /api/qualitygates/show >/dev/null 2>&1; then
  api -X POST --data-urlencode "name=$GATE" /api/qualitygates/create >/dev/null
fi
# conditions remises à zéro puis recréées : les seuils restent ceux de ce script
for id in $(api -G --data-urlencode "name=$GATE" /api/qualitygates/show | grep -o '"id":"[^"]*"' | cut -d'"' -f4); do
  api -X POST -d "id=$id" /api/qualitygates/delete_condition
done
condition() { # METRIQUE OPERATEUR SEUIL
  api -X POST --data-urlencode "gateName=$GATE" -d "metric=$1" -d "op=$2" -d "error=$3" \
    /api/qualitygates/create_condition >/dev/null
  printf '   %-42s %s %s\n' "$1" "$2" "$3"
}
condition coverage                                 LT 80   # couverture >= 80 %
condition duplicated_lines_density                 GT 2.9  # duplication < 3 % (mesure à 0,1 près)
condition software_quality_maintainability_rating  GT 1    # maintenabilité A (dette <= 5 %)
condition software_quality_reliability_rating      GT 1    # fiabilité A
condition software_quality_security_rating         GT 3    # aucune vulnérabilité bloquante ou haute
api -X POST --data-urlencode "name=$GATE" /api/qualitygates/set_as_default

echo "== Jeton d'analyse (révoqué en fin de script)"
JETON_NOM="analyse-$(date +%Y%m%d%H%M%S)-$$"
SONAR_TOKEN="$(api -X POST -d "name=$JETON_NOM" -d type=GLOBAL_ANALYSIS_TOKEN /api/user_tokens/generate \
  | grep -o '"token":"[^"]*"' | cut -d'"' -f4)"
[[ -n "$SONAR_TOKEN" ]] || { echo "Jeton non créé"; exit 1; }
[[ -n "${GITHUB_ACTIONS:-}" ]] && echo "::add-mask::$SONAR_TOKEN"
export SONAR_TOKEN   # lu par le scanner Maven : le jeton n'apparaît pas dans la ligne de commande
trap 'api -X POST -d "name=$JETON_NOM" /api/user_tokens/revoke || true' EXIT

echecs=()
for service in "${services[@]}"; do
  echo "== Analyse de $service"
  if ! (cd "services/$service" && ./mvnw -B $construire \
          org.sonarsource.scanner.maven:sonar-maven-plugin:sonar \
          -Dsonar.host.url="$SONAR_URL" \
          -Dsonar.qualitygate.wait=true -Dsonar.qualitygate.timeout=300); then
    echecs+=("$service")
  fi
  # mesures sur tout le code, reprises dans docs/indicateurs.md
  api -G -d "component=petite-maison-$service" \
    -d metricKeys=coverage,duplicated_lines_density,sqale_debt_ratio,sqale_index,software_quality_maintainability_rating,software_quality_reliability_rating,software_quality_security_rating,security_hotspots,ncloc,alert_status \
    /api/measures/component | grep -o '"metric":"[^"]*","value":"[^"]*"' \
    | sed 's/"metric":"\([^"]*\)","value":"\([^"]*\)"/   \1 = \2/' || true
done

echo "== Tableau de bord : $SONAR_URL/projects"
if [[ ${#echecs[@]} -gt 0 ]]; then
  echo "ÉCHEC (build ou quality gate) : ${echecs[*]}"
  exit 1
fi
echo "Quality gate OK pour : ${services[*]}"
