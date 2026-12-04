# Contexte du projet (lu automatiquement par Claude Code)

## Le projet
POC académique (CESI, MAALSI, bloc « Superviser et assurer le développement des applications logicielles »),
soutenance individuelle de 20 min + 15 min d'échange. Cas fictif : **La Petite Maison de l'Épouvante**
(fanzine horreur, 4 magasins, festival, collectif Evil Ed) veut une plateforme de vente et de communauté.
Je joue le rôle de Lead Developer.

**Fonctionnalité du POC** : troc communautaire + notification des membres intéressés.
Backlog : US1 publier une annonce, US2 lister (membre connecté), US3 centres d'intérêt, US4 notification,
US5 modération. back-troc porte US1/US2/US5, back-notif porte US3/US4.

## Exigences d'évaluation à respecter
- Au moins 2 types de tests automatisés dans la CI, liés aux indicateurs qualité
  (fonctionnalité, performance, maintenabilité, fiabilité + sécurité).
- Sécurité : HTTPS, authentification/autorisation (Keycloak), scan de vulnérabilités.
- Observabilité : métriques Prometheus/Grafana, logs structurés.
- Communication interservices (Kafka), orchestration Kubernetes **en local (Minikube), aucun fournisseur cloud**.
- Remarques du prof : KISS, DRY, **jamais de mot de passe en dur** (.env minimum), `network.yaml`,
  remédiation appuyée sur ISO/IEC 27001/27002.

## Stack
Java 21 / Spring Boot 3.5, Maven, React (npm), PostgreSQL 17, Kafka 4.1 (KRaft), Keycloak 26, nginx,
Prometheus/Grafana, GitHub Actions. Dev local : Docker Compose. Plus tard : Minikube + Argo CD.

## Commandes
```bash
./scripts/init-local.sh            # génère .env (secrets aléatoires) + certificat TLS
docker compose up -d --build       # démarre la stack
./scripts/create-demo-users.sh     # comptes Keycloak (voir « Comptes de démo »), supprime les anciens
./scripts/demo-troc.sh             # démo back-troc de bout en bout
cd services/back-troc && ./mvnw verify   # unitaires + intégration (Testcontainers, Docker requis) + JaCoCo ≥ 80 %
```
Poste de dev sous Windows + Git Bash :
- JDK 21 Temurin installé (winget) mais pas par défaut (Java 25) :
  `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot"` avant `./mvnw`.
- `MSYS_NO_PATHCONV=1` uniquement sur les commandes `docker exec` (chemins Linux) ; exporté globalement,
  il casse les chemins de fichiers temporaires passés à curl.
- Corps JSON accentués envoyés à curl par stdin (`--data-binary @-`) : en argument, ils sont transcodés
  dans la page de code Windows et ne sont plus de l'UTF-8 valide.

## back-troc (services/back-troc)
- Package `fr.petitemaison.troc` : `annonce` (entité, service, contrôleur, dto), `securite`, `evenement`, `erreur`.
- API : `POST /api/troc/annonces` (membre), `GET /api/troc/annonces?categorie=&page=&taille=` et
  `GET /api/troc/annonces/{id}` (membre), `PATCH /api/troc/annonces/{id}/masquer` (moderateur). Toute autre route : refusée.
- JWT : signature via JWKS interne, émetteur `https://localhost/auth/realms/petitemaison`, audience `pme-api`,
  rôles dans `realm_access.roles`. Erreurs au format ProblemDetail, sans stack trace.
- Événement Kafka `troc.annonce-publiee`, envoyé après commit, clé = catégorie, JSON :
  `{id, titre, categorie, type, auteurId, publieeLe (ISO-8601)}`. `auteurId` = « sub » Keycloak
  (identifiant opaque) : back-notif s'en sert pour le critère US4 « sauf l'auteur ». Ni description ni pseudo
  (minimisation RGPD, justification dans `AnnoncePubliee`). L'API REST, elle, n'expose jamais `auteurId`.
- Variables d'environnement : `TROC_DB_URL`, `TROC_DB_USER`, `TROC_DB_PASSWORD`, `KAFKA_BOOTSTRAP_SERVERS`,
  `JWT_JWK_SET_URI`, `JWT_ISSUER_URI`, `JWT_AUDIENCE`.
- Keycloak 26 : un compte sans prénom ni nom est « not fully set up » et ne reçoit pas de jeton
  (géré par `create-demo-users.sh`).

## Comptes de démo (Keycloak, e-mails @demo.local)
| Compte | Rôle | Usage dans la démo | Mot de passe (.env) |
|---|---|---|---|
| nourchene | membre | publie les annonces (US1/US2) | DEMO_MEMBRE_PASSWORD |
| alice | membre | intéressée par FIGURINE (US4) ; reçoit 403 si elle tente de masquer | DEMO_MEMBRE_PASSWORD |
| lilia | membre | intéressée par BD (US4) : ne doit pas être notifiée d'une FIGURINE | DEMO_MEMBRE_PASSWORD |
| emilie | moderateur | masque les annonces (US5) | DEMO_MODERATEUR_PASSWORD |

Les anciens comptes nour, bob.membre et mod.chloe ne sont plus utilisés.

## Conventions
- Code et commentaires en français (noms métier : Annonce, Categorie, TypeAnnonce…).
- Aucun secret dans le dépôt : variables d'environnement uniquement, `.env` ignoré par Git.
- Fins de ligne LF (`.gitattributes`).
- Tests unitaires `*Test.java` (Surefire), tests d'intégration `*IT.java` (Failsafe).
- Actuator sur le port 8081, jamais exposé par nginx.

## Décisions d'architecture
- **DRY : dans chaque service et dans la CI, pas entre services.** La sécurité (JWT Keycloak, rôles,
  401/403) et le gestionnaire d'erreurs ProblemDetail sont **dupliqués volontairement** dans back-troc et
  back-notif : chaque microservice se construit, se versionne et se déploie seul, sans bibliothèque commune
  qui les lierait. DRY est appliqué à l'intérieur de chaque service (mesuré par la duplication Sonar) et dans
  la CI (workflow réutilisable `.github/workflows/_service-maven.yml`).

## Limites connues (à reprendre dans le plan de remédiation)
- **Annonce masquée encore visible dans les notifications.** Quand un modérateur masque une annonce (US5),
  les notifications déjà créées par back-notif gardent son titre : un titre inapproprié reste visible.
  Correctif prévu : back-troc publie un événement `troc.annonce-masquee`, consommé par back-notif pour
  masquer ou supprimer les notifications concernées. Accepté pour le POC (KISS).

## État
Fait : infra Compose, réseaux segmentés, nginx TLS, Keycloak, comptes de démo,
back-troc (US1/US2/US5 : code, 45 tests unitaires + 2 tests d'intégration Testcontainers, couverture 100 %,
image Docker non-root, service Compose, workflow CI `.github/workflows/back-troc.yml`, `demo-troc.sh`).
À faire : back-notif (US3/US4), front React, pipeline CI/CD complet (SonarCloud, Trivy, ZAP),
Minikube + Argo CD, tests de charge JMeter, plan de remédiation.
