#!/usr/bin/env bash
# Prépare l'environnement local :
#  1. génère .env à partir de .env.example avec des mots de passe aléatoires ;
#     si .env existe, le complète avec les variables ajoutées depuis (valeurs existantes conservées)
#  2. génère un certificat TLS auto-signé pour https://localhost
# Aucun mot de passe n'est écrit à la main ni versionné.
set -euo pipefail
cd "$(dirname "$0")/.."

# 24 caractères aléatoires + majuscule, minuscule, chiffre et caractère spécial :
# satisfait les politiques de Keycloak (realm) et de SonarQube (compte admin)
mot_de_passe() { printf '%sAa1-' "$(openssl rand -base64 24 | tr -d '/+=' | cut -c1-24)"; }

# remplace chaque "change-me" du fichier par un mot de passe différent
remplir_secrets() {
  while grep -q 'change-me' "$1"; do
    sed -i.bak "0,/change-me/s//$(mot_de_passe)/" "$1"
  done
  rm -f "$1.bak"
}

if [[ ! -f .env ]]; then
  cp .env.example .env
  remplir_secrets .env
  chmod 600 .env
  echo ".env généré avec des mots de passe aléatoires (chmod 600)."
else
  ajouts="$(mktemp)"; trap 'rm -f "$ajouts"' EXIT
  while IFS= read -r ligne; do
    [[ "$ligne" =~ ^([A-Z_][A-Z0-9_]*)= ]] || continue
    grep -q "^${BASH_REMATCH[1]}=" .env || printf '%s\n' "$ligne" >> "$ajouts"
  done < .env.example
  if [[ -s "$ajouts" ]]; then
    remplir_secrets "$ajouts"
    printf '\n' >> .env; cat "$ajouts" >> .env
    echo ".env existant complété : $(cut -d= -f1 "$ajouts" | paste -sd' ' -)"
  else
    echo ".env existe déjà et est complet — conservé (supprime-le pour régénérer)."
  fi
fi

CERT_DIR=infra/nginx/certs
if [[ -f "$CERT_DIR/tls.crt" ]]; then
  echo "Certificat TLS déjà présent."
else
  openssl req -x509 -nodes -newkey rsa:2048 -days 365 \
    -keyout "$CERT_DIR/tls.key" -out "$CERT_DIR/tls.crt" \
    -subj "/CN=localhost/O=Petite Maison de l'Epouvante" \
    -addext "subjectAltName=DNS:localhost,IP:127.0.0.1" 2>/dev/null
  chmod 600 "$CERT_DIR/tls.key"
  echo "Certificat TLS auto-signé généré dans $CERT_DIR."
fi
