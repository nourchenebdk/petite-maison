#!/usr/bin/env bash
# Scan de vulnérabilités Trivy d'un service (même script en local et en CI : DRY).
#
#   ./scripts/trivy-scan.sh fs    back-troc   # dépendances Maven (services/back-troc/pom.xml)
#   ./scripts/trivy-scan.sh image back-troc   # image petite-maison/back-troc:${IMAGE_TAG:-local}
#
# Rapports dans rapports/trivy/SERVICE-TYPE.{txt,json,sarif} : toutes les vulnérabilités HIGH et
# CRITICAL, corrigeables ou non (transparence), y compris les risques acceptés (marqués comme tels).
# Risques acceptés : services/SERVICE/.trivyignore (justification + date d'expiration).
# Seuil bloquant : au moins une CRITICAL avec un correctif publié (--ignore-unfixed), hors risque
# accepté non expiré -> code de sortie 1. Trivy tourne dans son image officielle, figée par empreinte.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ $# -eq 2 && ( "$1" == fs || "$1" == image ) ]] || { echo "usage : $0 fs|image SERVICE"; exit 2; }
type="$1"; service="$2"; nom="$service-$type"
[[ -d "services/$service" ]] || { echo "service inconnu : $service"; exit 2; }
# surchargeable uniquement pour un poste derrière un proxy ou un antivirus qui inspecte le TLS
# (image dérivée qui ajoute son autorité de certification) ; la CI utilise toujours celle-ci
TRIVY_IMAGE="${TRIVY_IMAGE:-aquasec/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36}"

mkdir -p rapports/trivy "$HOME/.m2"
racine="$PWD"; m2="$HOME/.m2"
if pwd -W >/dev/null 2>&1; then   # Git Bash (Windows) : chemins Windows pour les montages Docker
  racine="$(pwd -W)"; m2="$(cd "$m2" && pwd -W)"; export MSYS_NO_PATHCONV=1
fi

# - base de vulnérabilités en cache dans un volume Docker (téléchargée une fois par poste ou par job) ;
# - dépôt Maven local en lecture seule : Trivy y lit les POM des dépendances au lieu d'interroger
#   Maven Central pour chacune (qui renvoie 429 et bloque l'IP au-delà d'un certain volume).
#   Il est rempli par ./mvnw (en CI : dependency:go-offline juste avant).
#   --offline-scan : Trivy n'interroge jamais Maven Central (en CI, le 2e scan était bloqué en 429).
trivy() {
  docker run --rm -v trivy-cache:/root/.cache/trivy -v "$racine:/src" -v "$m2:/root/.m2:ro" \
    -v /var/run/docker.sock:/var/run/docker.sock "$TRIVY_IMAGE" "$@"
}
if [[ "$type" == fs ]]; then cible="/src/services/$service"; else cible="petite-maison/$service:${IMAGE_TAG:-local}"; fi
exceptions=(); [[ -f "services/$service/.trivyignore" ]] && exceptions=(--ignorefile "/src/services/$service/.trivyignore")
hors_ligne=(); [[ "$type" == fs ]] && hors_ligne=(--offline-scan)

echo "== Trivy $type : $cible"
trivy "$type" --scanners vuln "${hors_ligne[@]}" --severity HIGH,CRITICAL "${exceptions[@]}" --show-suppressed \
  --format json --output "/src/rapports/trivy/$nom.json" "$cible"
trivy convert --format table --show-suppressed --output "/src/rapports/trivy/$nom.txt" "/src/rapports/trivy/$nom.json"
trivy convert --format sarif --output "/src/rapports/trivy/$nom.sarif" "/src/rapports/trivy/$nom.json"
cat "rapports/trivy/$nom.txt"

echo "== Seuil bloquant : CRITICAL corrigeable (hors risques acceptés de .trivyignore)"
trivy "$type" --scanners vuln "${hors_ligne[@]}" --skip-db-update --severity CRITICAL --ignore-unfixed "${exceptions[@]}" \
  --exit-code 1 --format table "$cible"
