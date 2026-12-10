#!/usr/bin/env bash
# Fonctions communes aux scripts Kubernetes (Minikube) : à sourcer, pas à exécuter.
#   source "$(dirname "$0")/lib/k8s-commun.sh"
# Compatible Git Bash (Windows) et Linux.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

etape() { printf '\n\033[1m== %s\033[0m\n' "$*"; }
ok()    { printf '   \033[32mOK\033[0m %s\n' "$*"; }
info()  { printf '   %s\n' "$*"; }
echec() { printf '   \033[31mECHEC\033[0m %s\n' "$*" >&2; exit 1; }

# Outils : sous Windows, le kubectl de Docker Desktop (1.32) passe souvent avant celui de winget
# dans le PATH, et il est trop ancien pour Kubernetes 1.37 (écart maximal : une version mineure).
KUBECTL_WINGET="${LOCALAPPDATA:-}/Microsoft/WinGet/Packages/Kubernetes.kubectl_Microsoft.Winget.Source_8wekyb3d8bbwe/kubectl.exe"
MINIKUBE_WINDOWS="/c/Program Files/Kubernetes/Minikube/minikube.exe"
if [[ -x "$KUBECTL_WINGET" ]]; then KUBECTL="$KUBECTL_WINGET"; else KUBECTL="$(command -v kubectl)"; fi
if command -v minikube >/dev/null; then MINIKUBE="$(command -v minikube)"; else MINIKUBE="$MINIKUBE_WINDOWS"; fi
kubectl()  { "$KUBECTL" "$@"; }
minikube() { "$MINIKUBE" "$@"; }

# Paramètres du cluster (poste à 7,9 Go de RAM, VM Docker limitée à 5 Go par .wslconfig)
MINIKUBE_MEMOIRE="${MINIKUBE_MEMOIRE:-4096}"
MINIKUBE_CPUS="${MINIKUBE_CPUS:-3}"
KUBERNETES_VERSION="${KUBERNETES_VERSION:-v1.37.0}"

# Compose et Minikube partagent la même VM Docker : jamais les deux en même temps.
verifier_compose_arrete() {
  local actifs
  actifs="$(docker ps --filter label=com.docker.compose.project=petite-maison --format '{{.Names}}')"
  if [[ -n "$actifs" ]]; then
    printf '   \033[31mECHEC\033[0m la stack Compose tourne encore :\n%s\n' "$(sed 's/^/     - /' <<<"$actifs")" >&2
    printf '   Compose et Minikube partagent la VM Docker (5 Go) et ne tournent jamais ensemble.\n' >&2
    printf '   Arrêtez-la d'"'"'abord : docker compose --profile qualite stop\n' >&2
    exit 1
  fi
}

# Un antivirus qui inspecte le TLS (Avast « analyse HTTPS ») remplace le certificat de l'API
# Kubernetes, même sur 127.0.0.1 : kubectl échoue alors en « certificate signed by unknown authority ».
verifier_tls_non_intercepte() {
  local serveur emetteur
  serveur="$(kubectl config view --minify -o jsonpath='{.clusters[0].cluster.server}' | sed 's|https://||')"
  emetteur="$(echo | openssl s_client -connect "$serveur" 2>/dev/null | openssl x509 -noout -issuer 2>/dev/null || true)"
  if grep -qi avast <<<"$emetteur"; then
    echec "l'API Kubernetes ($serveur) est interceptée par Avast ($emetteur). Désactivez l'analyse HTTPS d'Avast (Protection > Agent Web), puis relancez."
  fi
}

# Démarre le cluster s'il ne tourne pas : CNI Calico (applique les NetworkPolicies),
# metrics-server (kubectl top, HPA).
demarrer_minikube() {
  verifier_compose_arrete
  if minikube status --format '{{.Host}}' 2>/dev/null | grep -q Running; then
    ok "Minikube déjà démarré"
  else
    minikube start --driver=docker --cni=calico --memory="$MINIKUBE_MEMOIRE" --cpus="$MINIKUBE_CPUS" \
      --kubernetes-version="$KUBERNETES_VERSION" --addons=metrics-server
  fi
  verifier_tls_non_intercepte
  kubectl wait --for=condition=Ready nodes --all --timeout=180s >/dev/null
  kubectl -n kube-system rollout status daemonset/calico-node --timeout=300s >/dev/null
  kubectl -n kube-system rollout status deployment/metrics-server --timeout=300s >/dev/null
  ok "cluster prêt (Kubernetes $(kubectl version -o json | sed -n 's/.*"gitVersion": "\(v[^"]*\)".*/\1/p' | tail -1), Calico, metrics-server)"
}

# horodatage en secondes (mesure des temps de démarrage)
maintenant() { date +%s; }

# memoire_pods NAMESPACE [SELECTEUR] : somme des Mi de kubectl top (attend que les métriques existent)
memoire_pods() {
  local ns="$1" selecteur="${2:-}" args=(-n "$1" --no-headers) i
  [[ -n "$selecteur" ]] && args+=(-l "$selecteur")
  for i in $(seq 1 30); do
    if kubectl top pod "${args[@]}" >/dev/null 2>&1; then break; fi
    sleep 10
  done
  kubectl top pod "${args[@]}" | awk '{gsub("Mi","",$3); s+=$3} END {print s+0}'
}
