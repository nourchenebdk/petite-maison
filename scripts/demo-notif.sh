#!/usr/bin/env bash
# Démo de bout en bout de back-notif (US3 + US4), à travers les deux services et Kafka :
#   US3 : alice suit FIGURINE, lilia suit BD, nourchene suit aussi FIGURINE
#   US4 : nourchene publie une FIGURINE (back-troc) -> événement Kafka -> back-notif
#         alice est notifiée ; lilia (BD) et nourchene (l'auteur) ne le sont pas
#   alice marque sa notification comme lue ; lilia ne peut pas y toucher (404)
# Prérequis : docker compose up -d --build, puis ./scripts/create-demo-users.sh
source "$(dirname "$0")/lib/demo-commun.sh"

# annonces_notifiees : identifiants d'annonce présents dans la page de notifications ($CORPS)
annonces_notifiees() { grep -o '"annonceId":"[^"]*"' <<<"$CORPS" | cut -d'"' -f4; }
# notification_de ANNONCE : identifiant de la notification qui porte sur cette annonce ($CORPS)
notification_de() {
  tr '{' '\n' <<<"$CORPS" | grep -F "\"annonceId\":\"$1\"" | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}

etape "1. Jetons Keycloak (client pme-tests)"
JETON_NOURCHENE="$(jeton nourchene "$DEMO_MEMBRE_PASSWORD")"; exiger_jeton "$JETON_NOURCHENE" nourchene
JETON_ALICE="$(jeton alice "$DEMO_MEMBRE_PASSWORD")";         exiger_jeton "$JETON_ALICE" alice
JETON_LILIA="$(jeton lilia "$DEMO_MEMBRE_PASSWORD")";         exiger_jeton "$JETON_LILIA" lilia
ok "jetons obtenus pour nourchene, alice et lilia"

etape "2. Sans jeton : refusé"
appel GET /api/notifications
attendu 401 "GET /api/notifications sans jeton"

etape "3. US3 : centres d'intérêt"
appel PUT /api/notifications/interets "$JETON_ALICE" '{"categories":["FIGURINE"]}'
attendu 200 "alice suit FIGURINE"
appel PUT /api/notifications/interets "$JETON_LILIA" '{"categories":["BD"]}'
attendu 200 "lilia suit BD"
appel PUT /api/notifications/interets "$JETON_NOURCHENE" '{"categories":["FIGURINE"]}'
attendu 200 "nourchene suit FIGURINE"
appel GET /api/notifications/interets "$JETON_ALICE"
attendu 200 "GET centres d'intérêt d'alice"
echo "   $CORPS"

etape "4. US1 (back-troc) : nourchene publie une annonce FIGURINE"
appel POST /api/troc/annonces "$JETON_NOURCHENE" \
  "{\"titre\":\"Figurine Leatherface 1974 (démo $(date +%H%M%S))\",\"description\":\"Peinte à la main\",\"categorie\":\"FIGURINE\",\"type\":\"DON\"}"
attendu 201 "POST /api/troc/annonces"
ANNONCE="$(sed -n 's/.*"id":"\([^"]*\)".*/\1/p' <<<"$CORPS")"
[[ -n "$ANNONCE" ]] || echec "identifiant d'annonce absent : $CORPS"
ok "annonce $ANNONCE"

etape "5. US4 : alice est notifiée (Kafka -> back-notif)"
for _ in $(seq 1 15); do
  appel GET "/api/notifications?taille=50" "$JETON_ALICE"
  annonces_notifiees | grep -qx "$ANNONCE" && break
  sleep 1
done
annonces_notifiees | grep -qx "$ANNONCE" && ok "alice a reçu la notification" || echec "pas de notification pour alice : $CORPS"
NOTIFICATION="$(notification_de "$ANNONCE")"
[[ -n "$NOTIFICATION" ]] || echec "identifiant de notification introuvable"
echo "   notification $NOTIFICATION pour l'annonce $ANNONCE"

etape "6. US4 : ni lilia (BD) ni nourchene (l'auteur) ne sont notifiées"
appel GET "/api/notifications?taille=50" "$JETON_LILIA"
attendu 200 "GET notifications de lilia"
annonces_notifiees | grep -qx "$ANNONCE" && echec "lilia ne suit pas FIGURINE" || ok "lilia : aucune notification pour cette annonce"
appel GET "/api/notifications?taille=50" "$JETON_NOURCHENE"
attendu 200 "GET notifications de nourchene"
annonces_notifiees | grep -qx "$ANNONCE" && echec "l'auteur ne doit pas être notifié" || ok "nourchene (auteur) : aucune notification"

etape "7. Lecture d'une notification"
appel PATCH "/api/notifications/$NOTIFICATION/lue" "$JETON_LILIA"
attendu 404 "lilia tente de marquer la notification d'alice"
appel PATCH "/api/notifications/$NOTIFICATION/lue" "$JETON_ALICE"
attendu 200 "alice marque sa notification comme lue"
grep -q '"lue":true' <<<"$CORPS" && ok "notification lue" || echec "statut inattendu : $CORPS"

printf '\n\033[32mDémo back-notif réussie.\033[0m\n'
