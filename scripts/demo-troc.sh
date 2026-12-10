#!/usr/bin/env bash
# Démo de bout en bout de back-troc, en passant par nginx (HTTPS) comme un vrai client.
#   nourchene (membre)    : publie une annonce FIGURINE, la retrouve dans la liste
#   Kafka                 : l'événement troc.annonce-publiee est lu (clé = catégorie, sans description)
#   alice (membre)        : tente de masquer l'annonce -> 403
#   emilie (moderateur)   : masque l'annonce -> elle disparaît de la liste
# Mots de passe lus dans .env, jamais en dur. Prérequis : docker compose up -d --build
# (ou CIBLE=k8s : stack Minikube, lancé par ./scripts/deploy-k8s.sh demos)
# puis ./scripts/create-demo-users.sh
source "$(dirname "$0")/lib/demo-commun.sh"
TOPIC=troc.annonce-publiee

etape "1. Jetons Keycloak (client pme-tests)"
JETON_NOURCHENE="$(jeton nourchene "$DEMO_MEMBRE_PASSWORD")"; exiger_jeton "$JETON_NOURCHENE" nourchene
JETON_ALICE="$(jeton alice "$DEMO_MEMBRE_PASSWORD")";         exiger_jeton "$JETON_ALICE" alice
JETON_EMILIE="$(jeton emilie "$DEMO_MODERATEUR_PASSWORD")";   exiger_jeton "$JETON_EMILIE" emilie
ok "jetons obtenus pour nourchene, alice et emilie"

etape "2. US1 sans jeton : refusé"
appel POST /api/troc/annonces "" '{"titre":"Test","description":"x","categorie":"BD","type":"DON"}'
attendu 401 "POST /api/troc/annonces sans jeton"

etape "3. US1 : nourchene publie une annonce FIGURINE"
TITRE="Figurine Michael Myers 1978 (démo $(date +%H%M%S))"
appel POST /api/troc/annonces "$JETON_NOURCHENE" \
  "{\"titre\":\"$TITRE\",\"description\":\"Boîte d'origine, jamais déballée\",\"categorie\":\"FIGURINE\",\"type\":\"ECHANGE\"}"
attendu 201 "POST /api/troc/annonces"
ID="$(sed -n 's/.*"id":"\([^"]*\)".*/\1/p' <<<"$CORPS")"
[[ -n "$ID" ]] || echec "identifiant absent de la réponse : $CORPS"
echo "   Location : $(grep -i '^location:' "$ENTETES_TMP" | cut -d' ' -f2- | tr -d '\r')"
echo "   $CORPS"
grep -q '"auteurPseudo":"nourchene"' <<<"$CORPS" && ok "auteur affiché par son pseudo" || echec "pseudo absent"

etape "4. US2 : nourchene liste les annonces FIGURINE"
appel GET "/api/troc/annonces?categorie=FIGURINE&taille=50" "$JETON_NOURCHENE"
attendu 200 "GET /api/troc/annonces?categorie=FIGURINE"
grep -q "$ID" <<<"$CORPS" && ok "l'annonce $ID est dans la liste" || echec "annonce absente de la liste"

etape "5. Kafka : événement sur $TOPIC"
# MSYS_NO_PATHCONV=1 : sous Git Bash, ne pas convertir /opt/... en C:/... (uniquement pour
# docker exec ; curl, lui, a besoin de la conversion pour ses fichiers temporaires)
if [[ "${CIBLE:-compose}" == k8s ]]; then
  source scripts/lib/k8s-commun.sh   # kubectl adapté (version du cluster)
  kafka_exec() { MSYS_NO_PATHCONV=1 kubectl -n pme exec -i kafka-0 -- "$@"; }
else
  kafka_exec() { MSYS_NO_PATHCONV=1 docker compose exec -T kafka "$@"; }
fi
MESSAGES="$(kafka_exec /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic "$TOPIC" --from-beginning \
  --property print.key=true --property key.separator=' | ' --timeout-ms 10000 2>/dev/null || true)"
MESSAGE="$(grep -F "$ID" <<<"$MESSAGES" || true)"
[[ -n "$MESSAGE" ]] || echec "événement non trouvé pour $ID"
echo "   $MESSAGE"
[[ "$MESSAGE" == "FIGURINE | "* ]] && ok "clé = FIGURINE" || echec "clé inattendue"
grep -q '"description"' <<<"$MESSAGE" && echec "la description ne doit pas être transmise" || ok "pas de description (minimisation RGPD)"

etape "6. US5 : alice (membre) tente de masquer l'annonce"
appel PATCH "/api/troc/annonces/$ID/masquer" "$JETON_ALICE" '{"motif":"Je n aime pas"}'
attendu 403 "PATCH .../masquer par alice"

etape "7. US5 : emilie (moderateur) masque l'annonce"
appel PATCH "/api/troc/annonces/$ID/masquer" "$JETON_EMILIE" '{"motif":"Annonce de démonstration"}'
attendu 200 "PATCH .../masquer par emilie"
grep -q '"statut":"MASQUEE"' <<<"$CORPS" && ok "statut MASQUEE" || echec "statut inattendu : $CORPS"

etape "8. L'annonce masquée n'est plus visible"
appel GET "/api/troc/annonces?categorie=FIGURINE&taille=50" "$JETON_NOURCHENE"
attendu 200 "GET /api/troc/annonces?categorie=FIGURINE"
grep -q "$ID" <<<"$CORPS" && echec "l'annonce masquée apparaît encore" || ok "absente de la liste"
appel GET "/api/troc/annonces/$ID" "$JETON_NOURCHENE"
attendu 404 "GET /api/troc/annonces/$ID"

printf '\n\033[32mDémo back-troc réussie.\033[0m\n'
