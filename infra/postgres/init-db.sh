#!/bin/sh
# Exécuté automatiquement à la création du volume PostgreSQL.
# 1 instance PostgreSQL (KISS), 1 base + 1 compte dédié par service
# (database-per-service : un service ne peut pas lire les données d'un autre).
# Les mots de passe viennent des variables d'environnement (.env), jamais en dur.
#
# Idempotent : une base ou un compte qui existe déjà est conservé. Pour ajouter une
# base sur un volume existant (ex. sonar), sans perte de données :
#   docker compose up -d postgres     # recrée le conteneur avec les variables du .env
#   docker compose exec postgres sh /docker-entrypoint-initdb.d/init-db.sh
set -eu

create_db() {
  db="$1"; user="$2"; password="$3"
  # \gexec exécute l'ordre produit par le SELECT : rien si le compte ou la base existe déjà
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
       -v db="$db" -v usr="$user" -v pwd="$password" <<'EOSQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'usr', :'pwd')
 WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'usr') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'db', :'usr')
 WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'db') \gexec
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
EOSQL
  echo "Base '$db' prête pour le compte '$user'"
}

create_db keycloak keycloak "$KEYCLOAK_DB_PASSWORD"
create_db troc     troc     "$TROC_DB_PASSWORD"
create_db notif    notif    "$NOTIF_DB_PASSWORD"
# SonarQube (profil Compose "qualite") : absent de Kubernetes, donc facultatif
if [ -n "${SONAR_DB_PASSWORD:-}" ]; then create_db sonar sonar "$SONAR_DB_PASSWORD"; fi
