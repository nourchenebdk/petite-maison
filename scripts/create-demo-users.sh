#!/usr/bin/env bash
# Crée les comptes de démo dans Keycloak (realm petitemaison).
# Les mots de passe sont lus dans .env — jamais en dur dans le code.
# Usage : ./scripts/create-demo-users.sh              (stack Compose démarrée)
#         CIBLE=k8s ./scripts/create-demo-users.sh    (stack Minikube, namespace pme)
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash (Windows) : ne pas convertir /opt/... en C:/...
cd "$(dirname "$0")/.."
set -a; source .env; set +a

if [[ "${CIBLE:-compose}" == k8s ]]; then
  source scripts/lib/k8s-commun.sh   # kubectl adapté (version du cluster)
  kc() { kubectl -n pme exec -i deploy/keycloak -- /opt/keycloak/bin/kcadm.sh "$@"; }
else
  kc() { docker compose exec -T keycloak //opt/keycloak/bin/kcadm.sh "$@"; }
fi

kc config credentials --server http://localhost:8080/auth --realm master \
   --user "$KEYCLOAK_ADMIN_USER" --password "$KEYCLOAK_ADMIN_PASSWORD"

# Tout nouvel inscrit peut consulter / gérer son compte (console "Account")
kc add-roles -r petitemaison --rname default-roles-petitemaison \
   --cclientid account --rolename view-profile --rolename manage-account

user_id() {
  kc get users -r petitemaison -q username="$1" -q exact=true \
     --fields id --format csv --noquotes | tr -d '\r'
}

# Le profil utilisateur Keycloak 26 exige prénom et nom : sans eux, le compte est
# « not fully set up » et aucun jeton n'est délivré. Ils sont donc toujours (re)définis.
create_user() {
  local username="$1" email="$2" password="$3" role="$4"
  local prenom="${username^}"
  kc create users -r petitemaison -s username="$username" -s email="$email" \
     -s firstName="$prenom" -s lastName=Demo \
     -s enabled=true -s emailVerified=true 2>/dev/null || echo "  ($username existe déjà)"
  kc update "users/$(user_id "$username")" -r petitemaison \
     -s email="$email" -s firstName="$prenom" -s lastName=Demo -s emailVerified=true
  kc set-password -r petitemaison --username "$username" --new-password "$password"
  kc add-roles   -r petitemaison --uusername "$username" --rolename "$role"
  echo "Utilisateur '$username' prêt (rôle : $role)"
}

delete_user() {
  local username="$1" id
  id="$(user_id "$username")"
  if [[ -n "$id" ]]; then
    kc delete "users/$id" -r petitemaison
    echo "Ancien compte '$username' supprimé"
  fi
}

# Client de test pme-tests (flux password, dev uniquement) : jetons de 15 min au lieu de 5, pour qu'un
# scan ZAP ne s'interrompe pas. Déjà dans le realm importé ; réappliqué ici pour un realm existant
# (l'import ne remplace pas un realm déjà présent). À supprimer en production : voir CLAUDE.md.
client_tests_id="$(kc get clients -r petitemaison -q clientId=pme-tests --fields id --format csv --noquotes | tr -d '\r')"
kc update "clients/$client_tests_id" -r petitemaison -s 'attributes."access.token.lifespan"=900'

# Anciens comptes de démo (remplacés ci-dessous) : supprimés s'ils existent
for ancien in nour bob.membre mod.chloe; do delete_user "$ancien"; done

# Scénario de démo :
#  nourchene publie les annonces (US1/US2)
#  alice s'intéresse aux FIGURINE, lilia aux BD (US3/US4 : seule alice est notifiée d'une FIGURINE)
#  emilie modère (US5)
create_user nourchene  nourchene@demo.local  "$DEMO_MEMBRE_PASSWORD"     membre
create_user alice      alice@demo.local      "$DEMO_MEMBRE_PASSWORD"     membre
create_user lilia      lilia@demo.local      "$DEMO_MEMBRE_PASSWORD"     membre
create_user emilie     emilie@demo.local     "$DEMO_MODERATEUR_PASSWORD" moderateur
