#!/usr/bin/env bash
# Scan de vulnérabilités Trivy (même script en local et en CI : DRY).
#
#   ./scripts/trivy-scan.sh fs    services/back-troc            back-troc-fs     # dépendances Maven (pom.xml)
#   ./scripts/trivy-scan.sh image petite-maison/back-troc:local back-troc-image  # image Docker construite
#
# Rapports dans rapports/trivy/NOM.{txt,json,sarif} : toutes les vulnérabilités HIGH et CRITICAL,
# corrigeables ou non (transparence). Seuil bloquant : au moins une CRITICAL avec un correctif publié
# (--ignore-unfixed) -> code de sortie 1. Trivy tourne dans son image officielle, figée par empreinte.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ $# -eq 3 ]] || { echo "usage : $0 fs|image CIBLE NOM"; exit 2; }
type="$1"; cible="$2"; nom="$3"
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
trivy() {
  docker run --rm -v trivy-cache:/root/.cache/trivy -v "$racine:/src" -v "$m2:/root/.m2:ro" \
    -v /var/run/docker.sock:/var/run/docker.sock "$TRIVY_IMAGE" "$@"
}
[[ "$type" == fs ]] && cible="/src/$cible"

echo "== Trivy $type : $cible"
trivy "$type" --scanners vuln --severity HIGH,CRITICAL --format json --output "/src/rapports/trivy/$nom.json" "$cible"
trivy convert --format table --output "/src/rapports/trivy/$nom.txt" "/src/rapports/trivy/$nom.json"
trivy convert --format sarif --output "/src/rapports/trivy/$nom.sarif" "/src/rapports/trivy/$nom.json"
cat "rapports/trivy/$nom.txt"

echo "== Seuil bloquant : CRITICAL corrigeable"
trivy "$type" --scanners vuln --skip-db-update --severity CRITICAL --ignore-unfixed --exit-code 1 \
  --format table "$cible"
