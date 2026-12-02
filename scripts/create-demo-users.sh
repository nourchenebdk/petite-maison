#!/usr/bin/env bash
# Crée les comptes de démo dans Keycloak (realm petitemaison).
# Les mots de passe sont lus dans .env — jamais en dur dans le code.
# Usage : ./scripts/create-demo-users.sh   (une fois la stack démarrée)
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash (Windows) : ne pas convertir /opt/... en C:/...
cd "$(dirname "$0")/.."
set -a; source .env; set +a

kc() { docker compose exec -T keycloak //opt/keycloak/bin/kcadm.sh "$@"; }

kc config credentials --server http://localhost:8080/auth --realm master \
   --user "$KEYCLOAK_ADMIN_USER" --password "$KEYCLOAK_ADMIN_PASSWORD"

# Tout nouvel inscrit peut consulter / gérer son compte (console "Account")
kc add-roles -r petitemaison --rname default-roles-petitemaison \
   --cclientid account --rolename view-profile --rolename manage-account

create_user() {
  local username="$1" email="$2" password="$3" role="$4"
  kc create users -r petitemaison -s username="$username" -s email="$email" \
     -s enabled=true -s emailVerified=true 2>/dev/null || echo "  ($username existe déjà)"
  kc set-password -r petitemaison --username "$username" --new-password "$password"
  kc add-roles   -r petitemaison --uusername "$username" --rolename "$role"
  echo "Utilisateur '$username' prêt (rôle : $role)"
}

create_user nour           nour@demo.local  "$DEMO_MEMBRE_PASSWORD"     membre
create_user bob.membre     bob@demo.local   "$DEMO_MEMBRE_PASSWORD"     membre
create_user mod.chloe      chloe@demo.local "$DEMO_MODERATEUR_PASSWORD" moderateur
