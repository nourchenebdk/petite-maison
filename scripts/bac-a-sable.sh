#!/usr/bin/env bash
# Expérimentation en bac à sable sur Minikube (protocole : docs/experimentation/protocole.md).
#   ./scripts/bac-a-sable.sh kafka-statefulset   # option A : Kafka KRaft en StatefulSet
#   ./scripts/bac-a-sable.sh kafka-strimzi       # option B : Kafka KRaft via l'opérateur Strimzi
#   ./scripts/bac-a-sable.sh cert-manager        # CA locale + certificat TLS de nginx
#   ./scripts/bac-a-sable.sh nettoyer            # supprime le namespace bac-a-sable
# Chaque option tourne seule dans le namespace bac-a-sable (mesures de RAM comparables), puis est
# supprimée. Mesures écrites dans rapports/bac-a-sable/<option>.txt (format CLE=valeur).
# Les images sont téléchargées avant le chronomètre : le temps de démarrage mesuré n'inclut pas
# le réseau.
source "$(dirname "$0")/lib/k8s-commun.sh"

NS=bac-a-sable
DOSSIER=deploy/bac-a-sable
SORTIE=rapports/bac-a-sable
STRIMZI_VERSION=1.3.1
CERT_MANAGER_VERSION=v1.21.3
mkdir -p "$SORTIE"

[[ $# -eq 1 ]] || { sed -n '2,6p' "$0"; exit 2; }

mesure() { # mesure FICHIER CLE VALEUR : affiche et enregistre
  printf '   %-28s %s\n' "$2" "$3"
  printf '%s=%s\n' "$2" "$3" >>"$1"
}

preparer_namespace() {
  kubectl create namespace "$NS" --dry-run=client -o yaml | kubectl apply -f - >/dev/null
  # même niveau d'exigence que la future stack : Kubernetes refuse tout pod non conforme
  kubectl label namespace "$NS" --overwrite \
    pod-security.kubernetes.io/enforce=restricted pod-security.kubernetes.io/warn=restricted >/dev/null
}

pre_telecharger() { # images dans le nœud Minikube, hors chronomètre
  local image
  for image in "$@"; do
    info "image $image"
    minikube ssh -- docker pull -q "$image" >/dev/null
  done
}

# test_kafka FICHIER BOOTSTRAP MODE : lance le Job de test et enregistre son résultat
test_kafka() {
  local fichier="$1" bootstrap="$2" mode="$3" nom="test-kafka-$3" journal
  kubectl -n "$NS" delete job "$nom" --ignore-not-found >/dev/null
  sed -e "s|__BOOTSTRAP__|$bootstrap|" -e "s|__MODE__|$mode|" -e "s|__NOM__|$nom|" \
    "$DOSSIER/test-kafka-job.yaml" | kubectl -n "$NS" apply -f - >/dev/null
  kubectl -n "$NS" wait --for=condition=complete "job/$nom" --timeout=300s >/dev/null \
    || { kubectl -n "$NS" logs "job/$nom" --tail=30; echec "test Kafka ($mode)"; }
  journal="$(kubectl -n "$NS" logs "job/$nom")"
  if [[ "$mode" == complet ]]; then
    mesure "$fichier" publication "$(grep -E 'records sent' <<<"$journal" | tail -1)"
  fi
  mesure "$fichier" "messages_lus_$mode" "$(sed -n 's/^MESSAGES_LUS=//p' <<<"$journal")"
  [[ "$(sed -n 's/^MESSAGES_LUS=//p' <<<"$journal")" == 1000 ]] || echec "1000 messages attendus ($mode)"
  ok "1000 messages relus ($mode)"
}

stabiliser() { info "stabilisation 3 min avant la mesure de RAM..."; sleep 180; }

kafka_statefulset() {
  local f="$SORTIE/kafka-statefulset.txt" t0 t1
  : >"$f"
  etape "Option A : Kafka KRaft en StatefulSet (apache/kafka:4.1.0)"
  pre_telecharger apache/kafka:4.1.0
  t0="$(maintenant)"
  kubectl -n "$NS" apply -f "$DOSSIER/kafka-statefulset.yaml" >/dev/null
  kubectl -n "$NS" rollout status statefulset/kafka --timeout=600s >/dev/null
  t1="$(maintenant)"
  mesure "$f" demarrage_s "$((t1 - t0))"

  test_kafka "$f" kafka-0.kafka:9092 complet

  stabiliser
  mesure "$f" ram_kafka_mi "$(memoire_pods "$NS" app=kafka)"
  mesure "$f" ram_totale_mi "$(memoire_pods "$NS" app=kafka)"

  etape "Redémarrage du broker : les messages doivent survivre (volume persistant)"
  t0="$(maintenant)"
  kubectl -n "$NS" delete pod kafka-0 --wait=true >/dev/null
  kubectl -n "$NS" rollout status statefulset/kafka --timeout=600s >/dev/null
  kubectl -n "$NS" wait --for=condition=Ready pod/kafka-0 --timeout=600s >/dev/null
  mesure "$f" redemarrage_s "$(($(maintenant) - t0))"
  test_kafka "$f" kafka-0.kafka:9092 lecture

  etape "Complexité"
  mesure "$f" crd_installees 0
  mesure "$f" pods 1
  mesure "$f" lignes_yaml_ecrites "$(grep -cvE '^\s*(#|$)' "$DOSSIER/kafka-statefulset.yaml")"
  mesure "$f" version_kafka 4.1.0

  etape "Nettoyage"
  kubectl -n "$NS" delete -f "$DOSSIER/kafka-statefulset.yaml" --wait=true >/dev/null
  kubectl -n "$NS" delete pvc -l app=kafka --wait=true >/dev/null
  ok "option A supprimée"
}

kafka_strimzi() {
  local f="$SORTIE/kafka-strimzi.txt" operateur="$SORTIE/strimzi-$STRIMZI_VERSION.yaml" t0 t1 t2
  : >"$f"
  etape "Option B : Kafka KRaft via Strimzi $STRIMZI_VERSION"
  curl -sSfL -o "$operateur" \
    "https://github.com/strimzi/strimzi-kafka-operator/releases/download/$STRIMZI_VERSION/strimzi-cluster-operator-$STRIMZI_VERSION.yaml"
  # le fichier publié vise le namespace "myproject" : on le remplace par le nôtre
  sed -i "s/namespace: myproject/namespace: $NS/" "$operateur"
  pre_telecharger "quay.io/strimzi/operator:$STRIMZI_VERSION" "quay.io/strimzi/kafka:$STRIMZI_VERSION-kafka-4.3.2"

  t0="$(maintenant)"
  # CRD trop volumineuses pour l'annotation de "kubectl apply" classique : application côté serveur
  kubectl -n "$NS" apply --server-side -f "$operateur" >/dev/null
  # pods générés conformes au niveau "restricted" de Pod Security (sinon refusés par le namespace)
  kubectl -n "$NS" set env deployment/strimzi-cluster-operator \
    STRIMZI_POD_SECURITY_PROVIDER_CLASS=restricted >/dev/null
  kubectl -n "$NS" rollout status deployment/strimzi-cluster-operator --timeout=600s >/dev/null
  t1="$(maintenant)"
  mesure "$f" demarrage_operateur_s "$((t1 - t0))"
  kubectl -n "$NS" apply -f "$DOSSIER/strimzi-kafka.yaml" >/dev/null
  kubectl -n "$NS" wait --for=condition=Ready kafka/pme --timeout=900s >/dev/null \
    || { kubectl -n "$NS" get kafka,pods; echec "Kafka Strimzi pas prêt"; }
  t2="$(maintenant)"
  mesure "$f" demarrage_kafka_s "$((t2 - t1))"
  mesure "$f" demarrage_s "$((t2 - t0))"

  test_kafka "$f" pme-kafka-bootstrap:9092 complet

  stabiliser
  local ram_op ram_kafka
  ram_op="$(memoire_pods "$NS" name=strimzi-cluster-operator)"
  ram_kafka="$(memoire_pods "$NS" strimzi.io/cluster=pme)"
  mesure "$f" ram_operateur_mi "$ram_op"
  mesure "$f" ram_kafka_mi "$ram_kafka"
  mesure "$f" ram_totale_mi "$((ram_op + ram_kafka))"

  etape "Redémarrage du broker : les messages doivent survivre (volume persistant)"
  t0="$(maintenant)"
  kubectl -n "$NS" delete pod pme-mixte-0 --wait=true >/dev/null
  sleep 5
  kubectl -n "$NS" wait --for=condition=Ready pod/pme-mixte-0 --timeout=600s >/dev/null
  mesure "$f" redemarrage_s "$(($(maintenant) - t0))"
  test_kafka "$f" pme-kafka-bootstrap:9092 lecture

  etape "Complexité"
  mesure "$f" crd_installees "$(grep -c '^kind: CustomResourceDefinition' "$operateur")"
  mesure "$f" objets_operateur "$(grep -c '^kind:' "$operateur")"
  mesure "$f" lignes_operateur "$(wc -l <"$operateur" | tr -d ' ')"
  mesure "$f" pods "$(kubectl -n "$NS" get pods --no-headers | grep -vc test-kafka)"
  mesure "$f" objets_crees_par_operateur "$(kubectl -n "$NS" get all,cm,secret,pvc,sa,role,rolebinding,networkpolicy,pdb -l strimzi.io/cluster=pme --no-headers 2>/dev/null | wc -l | tr -d ' ')"
  mesure "$f" lignes_yaml_ecrites "$(grep -cvE '^\s*(#|$)' "$DOSSIER/strimzi-kafka.yaml")"
  mesure "$f" version_kafka 4.3.2

  etape "Nettoyage"
  kubectl -n "$NS" delete -f "$DOSSIER/strimzi-kafka.yaml" --wait=true >/dev/null
  kubectl -n "$NS" delete pvc -l strimzi.io/cluster=pme --wait=true >/dev/null 2>&1 || true
  kubectl -n "$NS" delete -f "$operateur" --wait=true >/dev/null 2>&1 || true
  ok "option B supprimée (opérateur et CRD compris)"
}

cert_manager() {
  local f="$SORTIE/cert-manager.txt" t0 t1 t2 crt="$SORTIE/pme-tls.crt" ca="$SORTIE/pme-ca.crt" serie1 serie2 pf
  : >"$f"
  etape "cert-manager $CERT_MANAGER_VERSION : CA locale et certificat de nginx"
  pre_telecharger "quay.io/jetstack/cert-manager-controller:$CERT_MANAGER_VERSION" \
    "quay.io/jetstack/cert-manager-webhook:$CERT_MANAGER_VERSION" \
    "quay.io/jetstack/cert-manager-cainjector:$CERT_MANAGER_VERSION" \
    nginxinc/nginx-unprivileged:1.28-alpine
  t0="$(maintenant)"
  kubectl apply --server-side -f \
    "https://github.com/cert-manager/cert-manager/releases/download/$CERT_MANAGER_VERSION/cert-manager.yaml" >/dev/null
  kubectl -n cert-manager wait --for=condition=Available deployment --all --timeout=600s >/dev/null
  t1="$(maintenant)"
  mesure "$f" demarrage_s "$((t1 - t0))"

  # le webhook peut refuser les premières requêtes le temps de publier son certificat
  local i
  for i in $(seq 1 30); do
    kubectl apply -f "$DOSSIER/cert-manager-ca.yaml" >/dev/null 2>&1 && break
    sleep 5
  done
  kubectl -n cert-manager wait --for=condition=Ready certificate/pme-ca --timeout=120s >/dev/null
  kubectl -n "$NS" apply -f "$DOSSIER/certificat-nginx.yaml" >/dev/null
  kubectl -n "$NS" wait --for=condition=Ready certificate/pme-tls --timeout=120s >/dev/null
  t2="$(maintenant)"
  mesure "$f" emission_certificat_s "$((t2 - t1))"

  etape "Contenu du certificat"
  kubectl -n "$NS" get secret pme-tls -o jsonpath='{.data.tls\.crt}' | base64 -d >"$crt"
  kubectl -n "$NS" get secret pme-tls -o jsonpath='{.data.ca\.crt}' | base64 -d >"$ca"
  mesure "$f" sujet "$(openssl x509 -in "$crt" -noout -subject -nameopt RFC2253 | sed 's/^subject=//')"
  mesure "$f" emetteur "$(openssl x509 -in "$crt" -noout -issuer -nameopt RFC2253 | sed 's/^issuer=//')"
  mesure "$f" san "$(openssl x509 -in "$crt" -noout -ext subjectAltName | tail -1 | sed 's/^ *//')"
  mesure "$f" expiration "$(openssl x509 -in "$crt" -noout -enddate | sed 's/^notAfter=//')"
  serie1="$(openssl x509 -in "$crt" -noout -serial)"

  etape "nginx sert le certificat : chaîne de confiance vérifiée avec la CA locale"
  kubectl -n "$NS" apply -f "$DOSSIER/test-nginx-tls.yaml" >/dev/null
  kubectl -n "$NS" wait --for=condition=Ready pod/test-nginx-tls --timeout=180s >/dev/null
  kubectl -n "$NS" port-forward pod/test-nginx-tls 18443:8443 >/dev/null 2>&1 &
  pf=$!
  sleep 4
  if curl -sS --cacert "$ca" https://localhost:18443/ | grep -q 'TLS cert-manager OK'; then
    mesure "$f" curl_avec_ca "succès (certificat vérifié)"
  else
    kill "$pf" 2>/dev/null; echec "curl --cacert"
  fi
  if curl -sS https://localhost:18443/ >/dev/null 2>&1; then
    mesure "$f" curl_sans_ca "accepté (inattendu)"
  else
    mesure "$f" curl_sans_ca "refusé (CA inconnue du système, attendu)"
  fi
  kill "$pf" 2>/dev/null || true

  etape "Secret supprimé : cert-manager le recrée (nouvelle clé, nouveau numéro de série)"
  kubectl -n "$NS" delete secret pme-tls >/dev/null
  for i in $(seq 1 30); do
    kubectl -n "$NS" get secret pme-tls >/dev/null 2>&1 && break
    sleep 2
  done
  kubectl -n "$NS" wait --for=condition=Ready certificate/pme-tls --timeout=120s >/dev/null
  serie2="$(kubectl -n "$NS" get secret pme-tls -o jsonpath='{.data.tls\.crt}' | base64 -d | openssl x509 -noout -serial)"
  [[ "$serie1" != "$serie2" ]] || echec "le certificat n'a pas été réémis"
  mesure "$f" reemission "oui ($serie1 -> $serie2)"

  stabiliser
  mesure "$f" ram_totale_mi "$(memoire_pods cert-manager)"
  mesure "$f" pods "$(kubectl -n cert-manager get pods --no-headers | wc -l | tr -d ' ')"
  mesure "$f" crd_installees "$(kubectl get crd -o name | grep -c cert-manager.io)"
  mesure "$f" lignes_yaml_ecrites "$(cat "$DOSSIER/cert-manager-ca.yaml" "$DOSSIER/certificat-nginx.yaml" | grep -cvE '^\s*(#|$)')"

  kubectl -n "$NS" delete -f "$DOSSIER/test-nginx-tls.yaml" -f "$DOSSIER/certificat-nginx.yaml" >/dev/null
  kubectl -n "$NS" delete secret pme-tls --ignore-not-found >/dev/null
  ok "cert-manager reste installé (CA locale conservée) ; test supprimé"
}

case "$1" in
  kafka-statefulset) demarrer_minikube; preparer_namespace; kafka_statefulset ;;
  kafka-strimzi)     demarrer_minikube; preparer_namespace; kafka_strimzi ;;
  cert-manager)      demarrer_minikube; preparer_namespace; cert_manager ;;
  nettoyer)          kubectl delete namespace "$NS" --ignore-not-found; ok "namespace $NS supprimé" ;;
  *) sed -n '2,6p' "$0"; exit 2 ;;
esac
