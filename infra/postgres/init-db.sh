#!/bin/sh
# Exécuté une seule fois, à la création du volume PostgreSQL.
# 1 instance PostgreSQL (KISS), 1 base + 1 compte dédié par service
# (database-per-service : un service ne peut pas lire les données d'un autre).
# Les mots de passe viennent des variables d'environnement (.env), jamais en dur.
set -eu

create_db() {
  db="$1"; user="$2"; password="$3"
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
       -v db="$db" -v usr="$user" -v pwd="$password" <<'EOSQL'
CREATE ROLE :"usr" LOGIN PASSWORD :'pwd';
CREATE DATABASE :"db" OWNER :"usr";
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
EOSQL
  echo "Base '$db' créée pour le compte '$user'"
}

create_db keycloak keycloak "$KEYCLOAK_DB_PASSWORD"
create_db troc     troc     "$TROC_DB_PASSWORD"
create_db notif    notif    "$NOTIF_DB_PASSWORD"
