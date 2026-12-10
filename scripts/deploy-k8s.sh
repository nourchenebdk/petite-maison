#!/usr/bin/env bash
# Déploiement de la stack sur Minikube (Kubernetes local) et démonstrations.
#   ./scripts/deploy-k8s.sh                # = deployer : images, Secrets, ConfigMaps, manifestes, comptes, accès, démos
#   ./scripts/deploy-k8s.sh acces          # (re)lance l'accès https://localhost (port-forward vers nginx)
#   ./scripts/deploy-k8s.sh demos          # demo-troc.sh + demo-notif.sh à travers Minikube
#   ./scripts/deploy-k8s.sh mesures        # RAM et CPU réels (kubectl top) -> rapports/k8s/
#   ./scripts/deploy-k8s.sh charge         # montée en charge : HPA de back-troc 1 -> 2 réplicas
#   ./scripts/deploy-k8s.sh disponibilite  # pod supprimé puis recréé ; mise à jour progressive sans coupure
#   ./scripts/deploy-k8s.sh arreter        # coupe l'accès et arrête Minikube (données conservées)
# Prérequis : ./scripts/init-local.sh (.env + certificat), stack Compose ARRÊTÉE (même VM Docker).
# Variable : SANS_BUILD=1 pour réutiliser les images déjà construites dans Minikube.
source "$(dirname "$0")/lib/k8s-commun.sh"
set -a; source .env; set +a

NS=pme
SORTIE=rapports/k8s
PF_PID="$SORTIE/port-forward.pid"
mkdir -p "$SORTIE"

# kubectl apply idempotent d'un objet généré (Secret, ConfigMap) ; renvoie la ligne de résultat
appliquer() { kubectl apply -f - | tail -1; }

construire_images() {
  etape "Images des services (construites dans Minikube, jamais publiées)"
  local s
  for s in back-troc back-notif; do
    if [[ "${SANS_BUILD:-0}" == 1 ]] && minikube image ls | grep -q "petite-maison/$s:local"; then
      ok "$s : image existante réutilisée"
    else
      # -f explicite : sans lui, minikube sous Windows envoie un Dockerfile vide ;
      # le code retour reste 0 même en cas d'échec, d'où la vérification par image ls
      minikube image build -t "petite-maison/$s:local" -f Dockerfile "services/$s" >/dev/null
      minikube image ls | grep -q "petite-maison/$s:local" || echec "$s : construction de l'image échouée"
      ok "$s : petite-maison/$s:local construite"
    fi
  done
}

creer_secrets() {
  etape "Secrets depuis .env (jamais dans Git) et certificat auto-signé"
  [[ -f infra/nginx/certs/tls.crt ]] || echec "certificat absent : lancez ./scripts/init-local.sh"
  kubectl apply -f deploy/k8s/namespace.yaml >/dev/null
  # fichier temporaire lisible par l'utilisateur seul, effacé à la sortie : les mots de passe
  # ne passent pas sur la ligne de commande (visible dans la liste des processus)
  local env_tmp cle
  env_tmp="$(mktemp)"; chmod 600 "$env_tmp"; trap 'rm -f "$env_tmp"' RETURN
  for cle in POSTGRES_ADMIN_USER POSTGRES_ADMIN_PASSWORD KEYCLOAK_DB_PASSWORD TROC_DB_PASSWORD \
             NOTIF_DB_PASSWORD KEYCLOAK_ADMIN_USER KEYCLOAK_ADMIN_PASSWORD; do
    [[ -n "${!cle:-}" ]] || echec "$cle absent de .env (./scripts/init-local.sh)"
    printf '%s=%s\n' "$cle" "${!cle}" >>"$env_tmp"
  done
  info "pme-secrets : $(kubectl -n "$NS" create secret generic pme-secrets --from-env-file="$env_tmp" \
    --dry-run=client -o yaml | appliquer)"
  info "pme-tls     : $(kubectl -n "$NS" create secret tls pme-tls --cert=infra/nginx/certs/tls.crt \
    --key=infra/nginx/certs/tls.key --dry-run=client -o yaml | appliquer)"
}

# ConfigMaps créées depuis les fichiers de Compose (infra/), sans copie (DRY).
# Une ConfigMap modifiée relance le workload qui la lit (kubectl ne le fait pas seul).
creer_configmaps() {
  etape "ConfigMaps depuis infra/ (mêmes fichiers que Compose)"
  local r
  r="$(kubectl -n "$NS" create configmap postgres-init --from-file=init-db.sh=infra/postgres/init-db.sh \
    --dry-run=client -o yaml | appliquer)"; info "$r"
  r="$(kubectl -n "$NS" create configmap keycloak-realm \
    --from-file=petitemaison-realm.json=infra/keycloak/petitemaison-realm.json --dry-run=client -o yaml | appliquer)"
  info "$r"; [[ "$r" == *configured* ]] && RELANCER+=(deployment/keycloak)
  r="$(kubectl -n "$NS" create configmap nginx-conf --from-file=nginx.conf=infra/nginx/nginx.conf \
    --from-file=entetes-communs.conf=infra/nginx/entetes-communs.conf \
    --from-file=environnement.conf=deploy/k8s/nginx/environnement-k8s.conf --dry-run=client -o yaml | appliquer)"
  info "$r"; [[ "$r" == *configured* ]] && RELANCER+=(deployment/nginx)
  return 0
}

appliquer_manifestes() {
  etape "Manifestes deploy/k8s/ (kubectl apply)"
  # le Job de création des topics est rejoué à chaque déploiement (--if-not-exists)
  kubectl -n "$NS" delete job kafka-init --ignore-not-found >/dev/null
  # -n : les manifestes ne fixent pas le namespace (sinon les objets partent dans « default »)
  kubectl -n "$NS" apply -f deploy/k8s/ | sed 's/^/   /'
  local w
  for w in "${RELANCER[@]}"; do kubectl -n "$NS" rollout restart "$w" >/dev/null; info "$w relancé (configuration modifiée)"; done
  # nouvelles images construites : les Deployments des services repartent dessus
  if [[ "${SANS_BUILD:-0}" != 1 ]]; then
    kubectl -n "$NS" rollout restart deployment/back-troc deployment/back-notif >/dev/null
  fi
}

attendre() {
  etape "Attente des pods (sondes de disponibilité)"
  local t0 w
  t0="$(maintenant)"
  for w in statefulset/postgres statefulset/kafka deployment/keycloak deployment/back-troc \
           deployment/back-notif deployment/nginx; do
    kubectl -n "$NS" rollout status "$w" --timeout=600s >/dev/null || {
      kubectl -n "$NS" get pods; echec "$w pas prêt"; }
    ok "$w prêt"
  done
  kubectl -n "$NS" wait --for=condition=complete job/kafka-init --timeout=300s >/dev/null && ok "topics Kafka créés"
  info "stack prête en $(($(maintenant) - t0)) s"
}

lancer_acces() {
  etape "Accès https://localhost -> nginx (port-forward)"
  arreter_acces
  # en arrière-plan, détaché du script : l'accès reste ouvert pour les démos et le navigateur
  nohup "$KUBECTL" -n "$NS" port-forward svc/nginx 443:443 >"$SORTIE/port-forward.log" 2>&1 &
  echo $! >"$PF_PID"; disown
  local i
  for i in $(seq 1 20); do
    curl -sk -o /dev/null https://localhost/auth/realms/petitemaison && { ok "https://localhost ouvert (arrêt : $0 arreter)"; return; }
    sleep 1
  done
  cat "$SORTIE/port-forward.log"; echec "port-forward"
}

arreter_acces() {
  if [[ -f "$PF_PID" ]]; then kill "$(cat "$PF_PID")" 2>/dev/null || true; rm -f "$PF_PID"; fi
}

lancer_demos() {
  etape "Démos de bout en bout à travers Minikube"
  CIBLE=k8s ./scripts/demo-troc.sh  >"$SORTIE/demo-troc.log"  2>&1 && ok "demo-troc.sh : $(grep -c OK "$SORTIE/demo-troc.log") critères OK" \
    || { tail -20 "$SORTIE/demo-troc.log"; echec "demo-troc.sh"; }
  CIBLE=k8s ./scripts/demo-notif.sh >"$SORTIE/demo-notif.log" 2>&1 && ok "demo-notif.sh : $(grep -c OK "$SORTIE/demo-notif.log") critères OK" \
    || { tail -20 "$SORTIE/demo-notif.log"; echec "demo-notif.sh"; }
}

mesurer() {
  etape "Consommation réelle (kubectl top, après stabilisation)"
  local f="$SORTIE/kubectl-top.txt"
  memoire_pods "$NS" >/dev/null   # attend que metrics-server ait des mesures
  { date '+%Y-%m-%d %H:%M'; kubectl top node; echo; kubectl -n "$NS" top pod; echo
    kubectl -n kube-system top pod; } | tee "$f" | sed 's/^/   /'
  info "total namespace $NS : $(memoire_pods "$NS") Mi ; total kube-system : $(memoire_pods kube-system) Mi"
  info "enregistré dans $f"
}

# Charge interne au cluster : N boucles curl authentifiées sur la liste des annonces (requêtes
# en base), assez pour dépasser 70 % de la request CPU de back-troc (250m).
charge() {
  local jeton_membre duree=180 f="$SORTIE/hpa.txt" t0
  source scripts/lib/demo-commun.sh
  jeton_membre="$(jeton nourchene "$DEMO_MEMBRE_PASSWORD")"; exiger_jeton "$jeton_membre" nourchene
  etape "Montée en charge : $duree s de requêtes sur back-troc, HPA 1 -> 2"
  kubectl -n "$NS" delete pod charge --ignore-not-found >/dev/null
  kubectl -n "$NS" create secret generic charge-jeton --from-literal=jeton="$jeton_membre" \
    --dry-run=client -o yaml | kubectl apply -f - >/dev/null
  kubectl -n "$NS" apply -f - >/dev/null <<EOF
apiVersion: v1
kind: Pod
metadata: { name: charge, labels: { app: charge } }
spec:
  restartPolicy: Never
  securityContext: { runAsNonRoot: true, runAsUser: 100, seccompProfile: { type: RuntimeDefault } }
  containers:
    - name: curl
      image: curlimages/curl:8.17.0
      env:
        - name: JETON
          valueFrom: { secretKeyRef: { name: charge-jeton, key: jeton } }
      command: ["/bin/sh", "-c"]
      args:
        - |
          fin=\$((\$(date +%s) + $duree))
          for i in 1 2 3 4 5 6 7 8; do
            ( while [ \$(date +%s) -lt \$fin ]; do
                curl -s -o /dev/null -H "Authorization: Bearer \$JETON" "http://back-troc:8080/api/troc/annonces?taille=50"
              done ) &
          done
          wait
      resources: { requests: { cpu: 200m, memory: 32Mi }, limits: { memory: 64Mi } }
      securityContext: { allowPrivilegeEscalation: false, readOnlyRootFilesystem: true, capabilities: { drop: [ALL] } }
EOF
  : >"$f"; t0="$(maintenant)"
  # relevé toutes les 15 s pendant la charge puis pendant le retour à 1 réplica
  while (( $(maintenant) - t0 < duree + 240 )); do
    printf '%4ss  %s\n' "$(($(maintenant) - t0))" \
      "CPU $(kubectl -n "$NS" get hpa back-troc -o jsonpath='{.status.currentMetrics[0].resource.current.averageUtilization}')% (cible 70 %) | réplicas $(kubectl -n "$NS" get hpa back-troc -o jsonpath='{.status.currentReplicas}')" | tee -a "$f" | sed 's/^/   /'
    sleep 15
  done
  kubectl -n "$NS" delete pod charge --ignore-not-found >/dev/null
  kubectl -n "$NS" delete secret charge-jeton --ignore-not-found >/dev/null
  info "relevé enregistré dans $f"
}

# Disponibilité : requêtes continues par nginx pendant (1) une mise à jour progressive
# (maxUnavailable 0) et (2) la suppression brutale du pod de back-troc.
disponibilite() {
  local f="$SORTIE/disponibilite.txt" t0 codes
  source scripts/lib/demo-commun.sh
  local jeton_membre; jeton_membre="$(jeton nourchene "$DEMO_MEMBRE_PASSWORD")"; exiger_jeton "$jeton_membre" nourchene
  : >"$f"
  sonder() { # sonder FICHIER_CODES : une requête toutes les 0,5 s jusqu'à suppression du fichier témoin
    # --max-time 3 : une requête bloquée compte comme un échec (code 000) au lieu de figer la sonde
    # jusqu'au 504 de nginx (60 s) ; chaque ligne : « horodatage code »
    while [[ -f "$SORTIE/sonde.en-cours" ]]; do
      printf '%s %s\n' "$(maintenant)" "$(curl -sk --max-time 3 -o /dev/null -w '%{http_code}' \
        -H "Authorization: Bearer $jeton_membre" "https://localhost/api/troc/annonces?taille=1")" >>"$1"
      sleep 0.5
    done
  }
  bilan() { # bilan LIBELLE FICHIER_CODES : requêtes, échecs et fenêtre des échecs (du 1er au dernier)
    local total ok200 fenetre
    total="$(wc -l <"$2" | tr -d ' ')"; ok200="$(grep -c ' 200$' "$2" || true)"
    fenetre="$(awk '$2 != 200 { if (!d) d = $1; f = $1 } END { print (d ? f - d + 1 : 0) }' "$2")"
    printf '%s : %s requêtes, %s en succès, %s en échec (%s) ; fenêtre des échecs : %s s\n' "$1" "$total" "$ok200" \
      "$((total - ok200))" "$(awk '{print $2}' "$2" | sort | uniq -c | awk '{printf "%s×%s ", $1, $2}')" \
      "$fenetre" | tee -a "$f" | sed 's/^/   /'
  }

  etape "1. Mise à jour progressive de back-troc (rollout restart, maxUnavailable 0)"
  codes="$(mktemp)"; touch "$SORTIE/sonde.en-cours"; sonder "$codes" &
  t0="$(maintenant)"
  kubectl -n "$NS" rollout restart deployment/back-troc >/dev/null
  kubectl -n "$NS" rollout status deployment/back-troc --timeout=300s >/dev/null
  sleep 3; rm -f "$SORTIE/sonde.en-cours"; wait
  printf 'durée de la mise à jour : %s s\n' "$(($(maintenant) - t0))" | tee -a "$f" | sed 's/^/   /'
  bilan "mise à jour progressive" "$codes"

  etape "2. Suppression brutale du pod de back-troc (1 réplica) : Kubernetes le recrée"
  codes="$(mktemp)"; touch "$SORTIE/sonde.en-cours"; sonder "$codes" &
  t0="$(maintenant)"
  kubectl -n "$NS" delete pod -l app=back-troc --wait=false >/dev/null
  sleep 2
  kubectl -n "$NS" rollout status deployment/back-troc --timeout=300s >/dev/null
  kubectl -n "$NS" wait --for=condition=Ready pod -l app=back-troc --timeout=300s >/dev/null
  printf 'pod recréé et prêt en : %s s\n' "$(($(maintenant) - t0))" | tee -a "$f" | sed 's/^/   /'
  sleep 3; rm -f "$SORTIE/sonde.en-cours"; wait
  bilan "suppression du pod" "$codes"
  info "enregistré dans $f"
}

RELANCER=()
case "${1:-deployer}" in
  deployer)
    demarrer_minikube; construire_images; creer_secrets; creer_configmaps; appliquer_manifestes; attendre
    etape "Comptes de démo (Keycloak)"; CIBLE=k8s ./scripts/create-demo-users.sh >"$SORTIE/comptes.log" 2>&1 \
      && ok "comptes de démo prêts" || { tail -20 "$SORTIE/comptes.log"; echec "create-demo-users.sh"; }
    lancer_acces; lancer_demos ;;
  acces)         lancer_acces ;;
  demos)         lancer_demos ;;
  mesures)       mesurer ;;
  charge)        charge ;;
  disponibilite) disponibilite ;;
  arreter)       arreter_acces; minikube stop; ok "Minikube arrêté (données conservées)" ;;
  *) sed -n '2,10p' "$0"; exit 2 ;;
esac
