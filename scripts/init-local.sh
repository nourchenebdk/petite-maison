#!/usr/bin/env bash
# Prépare l'environnement local :
#  1. génère .env à partir de .env.example avec des mots de passe aléatoires
#  2. génère un certificat TLS auto-signé pour https://localhost
# Aucun mot de passe n'est écrit à la main ni versionné.
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ -f .env ]]; then
  echo ".env existe déjà — conservé (supprime-le pour régénérer)."
else
  cp .env.example .env
  while grep -q 'change-me' .env; do
    pwd="$(openssl rand -base64 24 | tr -d '/+=' | cut -c1-24)Aa1"
    sed -i.bak "0,/change-me/s//${pwd}/" .env
  done
  rm -f .env.bak
  chmod 600 .env
  echo ".env généré avec des mots de passe aléatoires (chmod 600)."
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
