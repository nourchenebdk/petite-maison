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
- Remarques du prof : KISS, DRY, une seule base de données, **jamais de mot de passe en dur** (.env minimum),
  `network.yaml`, expliquer la CI (outil de build) avec un schéma des outils et la capture d'un test unitaire,
  remédiation appuyée sur ISO/IEC 27001/27002.

## Grille d'évaluation : niveau B visé
- **Expérimentation** : protocole reproductible (environnement, étapes, technologies et leurs interactions,
  difficultés, limites, résultats qui justifient l'adoption).
- **Prototype** : valide les points clés de l'architecture (découpage, communication interservices, sécurité,
  hébergement, orchestration), documenté et facile à exécuter.
- **CI/CD** : schématisé, conforme aux exigences de développement et de mise en production, aucune étape
  manquante entre le développement et la production ; le POC intègre la plateforme conformément au processus décrit.
- **Environnement** : managé (= géré par l'orchestrateur Kubernetes local), disponibilité et montée en charge démontrées.
- **Indicateurs** : au moins 4 (fonctionnalité, performance, maintenabilité, fiabilité), mesurés, avec une analyse
  qui met en évidence des axes de réduction de la dette technique.
- **Tests** : processus formalisé (types, outils, sorties attendues, conformité réglementaire, parties prenantes),
  au moins 2 types appliqués avec succès.
- **Remédiation** : actions priorisées et justifiées contre les risques critiques du parc applicatif du SI,
  au moins 2 bonnes pratiques de sécurité dans le POC.
- **Compétences** : recensées, expertises à acquérir, action de formation détaillée (pas seulement un intitulé).
- **Présentation** : schémas lisibles, démo préparée, vocabulaire précis.

## Stack
Java 21 / Spring Boot 3.5, Maven, mini front HTML/JS servi par nginx (connexion Keycloak PKCE, liste et publication
d'annonces), PostgreSQL 17, Kafka 4.1 (KRaft), Keycloak 26, nginx,
Prometheus/Grafana, GitHub Actions. Qualité et sécurité : JaCoCo, SonarQube Community, gitleaks, Trivy,
OWASP ZAP. Dev local : Docker Compose. Orchestration : Minikube (manifestes simples dans `deploy/k8s/`).

## Commandes
```bash
./scripts/init-local.sh            # génère .env (secrets aléatoires) + certificat TLS
docker compose up -d --build       # démarre la stack
./scripts/create-demo-users.sh     # comptes Keycloak (voir « Comptes de démo »), supprime les anciens
./scripts/demo-troc.sh             # démo back-troc de bout en bout
./scripts/demo-notif.sh            # démo back-notif (US3/US4), à travers back-troc et Kafka
cd services/back-troc && ./mvnw verify   # unitaires + intégration (Testcontainers, Docker requis) + JaCoCo ≥ 80 %
cd services/back-notif && ./mvnw verify  # idem pour back-notif
./scripts/sonar-analyse.sh         # démarre SonarQube (profil qualite) et analyse les deux services
./scripts/trivy-scan.sh fs back-troc   # ou : image back-troc ; risques acceptés : services/*/.trivyignore
./scripts/zap-scan.sh              # DAST (stack démarrée + comptes de démo)
# Minikube (stack Compose ARRÊTÉE) :
./scripts/deploy-k8s.sh            # images (minikube image build), Secrets (.env), ConfigMaps (infra/), manifestes, comptes, accès, démos
./scripts/deploy-k8s.sh mesures    # ou : acces, demos, charge (HPA 1 -> 2), disponibilite, arreter
CIBLE=k8s ./scripts/create-demo-users.sh   # comptes de démo dans le Keycloak de Minikube
```
Les fonctions communes des démos (jetons, appels HTTP) sont dans `scripts/lib/demo-commun.sh`.
La CI appelle ces mêmes scripts (`_service-maven.yml`, `securite.yml`, `dast.yml`) ; rapports dans `rapports/` (ignoré).
Poste de dev sous Windows + Git Bash (7,9 Go de RAM) :
- JDK 21 Temurin (MSI winget) : `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot"`
  avant `./mvnw`.
- **Avast inspecte le TLS** (certificat « Avast Web/Mail Shield Root ») : Java a besoin de
  `MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT`, et les conteneurs (docker build des services,
  Trivy, apk/wget) échouent tant que l'analyse HTTPS d'Avast est active. La CI n'est pas concernée.
  Avast intercepte aussi 127.0.0.1, par intermittence (1 connexion sur 5 constatée) : l'API de Minikube
  devient injoignable (kubectl : « unknown authority »), détecté par `scripts/lib/k8s-commun.sh` (5 essais).
  Minikube ne peut pas non plus télécharger ses images (`registry.k8s.io`) : nœud « NotReady ».
  Vérification : le certificat de https://github.com doit être émis par Sectigo/DigiCert, pas par Avast.
  L'analyse peut se réactiver après un redémarrage du PC : la désactiver à nouveau.
- `MSYS_NO_PATHCONV=1` uniquement sur les commandes `docker exec` (chemins Linux) ; exporté globalement,
  il casse les chemins de fichiers temporaires passés à curl.
- Corps JSON accentués envoyés à curl par stdin (`--data-binary @-`) : en argument, ils sont transcodés
  dans la page de code Windows et ne sont plus de l'UTF-8 valide.
- **Compose et Minikube ne tournent jamais en même temps** (même VM Docker de 5 Go, `.wslconfig`) :
  `docker compose --profile qualite stop` avant Minikube, `minikube stop` avant Compose. Les scripts
  Minikube vérifient que la stack Compose est arrêtée et s'arrêtent sinon.
- Minikube 1.39 et kubectl 1.37 installés par winget (le kubectl 1.32 de Docker Desktop est trop ancien).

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

## back-notif (services/back-notif)
- Package `fr.petitemaison.notif` : `interet` (US3), `notification` (US4), `evenement` (consommateur Kafka,
  réessais + DLQ), `annonce` (Categorie, TypeAnnonce : copie du contrat de back-troc), `securite`, `erreur`.
- API (rôle membre, membre identifié par le `sub` du jeton) : `GET`/`PUT /api/notifications/interets`
  (remplace l'ensemble), `GET /api/notifications?page=&taille=`, `PATCH /api/notifications/{id}/lue`
  (404 si la notification n'appartient pas au membre). Toute autre route : refusée.
- Consomme `troc.annonce-publiee` (groupe `back-notif`) dans une classe propre au service (le contrat est le JSON).
  Notifie les intéressés sauf l'auteur ; idempotent (vérification + `UNIQUE (membre_id, annonce_id)`).
- Erreurs : 3 tentatives puis `troc.annonce-publiee.dlq`. Illisible (dont catégorie inconnue) ou incomplet
  (dont `auteurId` absent) : DLQ immédiate. Un message illisible y est copié tel quel, un message lisible
  y est republié tel que lu. Les événements publiés avant l'ajout de `auteurId` finissent en DLQ.
- Métriques : `notifications_creees_total{categorie}`, `spring_kafka_listener_seconds_*{error}`.
- Variables d'environnement : `NOTIF_DB_URL`, `NOTIF_DB_USER`, `NOTIF_DB_PASSWORD`, `KAFKA_BOOTSTRAP_SERVERS`,
  `JWT_JWK_SET_URI`, `JWT_ISSUER_URI`, `JWT_AUDIENCE`.
- nginx : la route `/api/notifications` est une regex `^/api/notifications(/|$)` (un préfixe avec barre finale
  redirigeait la liste en 301). `/api/troc` exact, toute autre adresse sous `/api` et, tant que le front n'est
  pas livré, `/` répondent 404 `application/problem+json` (`location @introuvable`) : jamais de page HTML ni de
  502. En-têtes communs (HSTS, CORP, Permissions-Policy) : `infra/nginx/entetes-communs.conf`, HSTS posé par
  nginx seul (celui des services amont est masqué).
- nginx écoute sur 8080/8443 (publiés sur 80/443 dans Compose, Service 443 -> 8443 dans Kubernetes) :
  même `infra/nginx/nginx.conf` pour l'image officielle (Compose) et l'image non-root (Kubernetes).
  Résolveur DNS et adresses amont (`$amont_*`) : `infra/nginx/environnement-compose.conf` et
  `deploy/k8s/nginx/environnement-k8s.conf` (noms complets des Services : le résolveur de nginx
  ignore les domaines de recherche).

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

## Observabilité
- **Métriques** : Prometheus (`infra/prometheus/prometheus.yml`) scrape `prometheus`, `keycloak:9000/metrics`,
  `back-troc:8081/actuator/prometheus` et `back-notif:8081/actuator/prometheus`, sur le réseau `monitoring`.
  Grafana (`127.0.0.1:3000`) a Prometheus en source de données provisionnée.
- **Logs** : JSON au format ECS (`logging.structured.format.console: ecs`) dans les deux services,
  prêts pour un agrégateur.
- **À faire** : tableau de bord Grafana (latence p95, taux d'erreurs, `notifications_creees_total`, DLQ).

## Décisions d'architecture
- **DRY : dans chaque service et dans la CI, pas entre services.** La sécurité (JWT Keycloak, rôles,
  401/403) et le gestionnaire d'erreurs ProblemDetail sont **dupliqués volontairement** dans back-troc et
  back-notif : chaque microservice se construit, se versionne et se déploie seul, sans bibliothèque commune
  qui les lierait. DRY est appliqué à l'intérieur de chaque service (mesuré par la duplication Sonar) et dans
  la CI (workflow réutilisable `.github/workflows/_service-maven.yml`).
- **SonarQube Community en conteneur, pas SonarCloud** : aucun service cloud dans le POC, outil
  auto-hébergé (CI comprise). En local : service `sonarqube` (profil Compose
  `qualite`, base `sonar` dans l'instance PostgreSQL unique). En CI : conteneur éphémère. Le même script
  `scripts/sonar-analyse.sh` sert aux deux. Poste à 7,9 Go de RAM (Docker limité à 5 Go) : lancer
  SonarQube stack arrêtée.
- **gitleaks dans un workflow séparé** (`securite.yml`, chaque push, PR comprises, tout le dépôt) : dans le
  workflow réutilisable, il tournerait deux fois et ignorerait les changements hors de `services/`.

## Limites connues (à reprendre dans le plan de remédiation)
- **Annonce masquée encore visible dans les notifications.** Quand un modérateur masque une annonce (US5),
  les notifications déjà créées par back-notif gardent son titre : un titre inapproprié reste visible.
  Correctif prévu : back-troc publie un événement `troc.annonce-masquee`, consommé par back-notif pour
  masquer ou supprimer les notifications concernées. Accepté pour le POC (KISS).
- **Client Keycloak `pme-tests` (flux password, jetons de 15 min).** Client de test (démos, ZAP, JMeter) qui
  utilise le flux « Resource Owner Password Credentials », déconseillé par OAuth 2.1, avec une durée de jeton
  portée à 15 min pour qu'un scan ZAP ne s'interrompe pas. **À supprimer en production** (piste de
  remédiation) : seul le front public avec PKCE reste.
- **Spring Boot 3.5.16 = dernière 3.5, fin du support open source.** Correctifs de sécurité forcés dans les
  deux `pom.xml` (Tomcat, Jackson, pilote PostgreSQL, lz4-java, snappy-java) : à retirer après la migration
  vers Spring Boot 4. `spring-webmvc` 6.2.19 garde 2 CVE CRITICAL (correctif en 7.0.9 seulement), non
  exploitables ici (ni XsltView ni SSE) : **risque accepté jusqu'au 2027-01-31** (`services/*/.trivyignore`,
  constat T1 de `docs/securite/resultats-scans.md`). Remédiation prioritaire : migration vers Spring Boot 4.
  Après l'expiration, Trivy refait échouer la CI : migrer ou renouveler la décision, jamais prolonger en silence.
- **Règle Sonar `java:S4502` (CSRF désactivé)** : constat accepté (décision du 2026-12-05) par
  `@SuppressWarnings("java:S4502")` justifié dans les deux `SecuriteConfig` (API sans état, jeton Bearer en
  en-tête, aucun cookie). À réactiver si l'authentification passe par cookie. Tout autre constat de scan :
  ne pas le masquer sans décision explicite de ma part.

- **Minikube** (constats A4 à A6 de `docs/securite/resultats-scans.md`) : Keycloak en `start-dev`, Kafka en
  PLAINTEXT, aucune NetworkPolicy (Minikube sans Calico) : le cloisonnement de `network.yaml` n'a pas
  d'équivalent dans le cluster. Remédiations documentées dans ce fichier.

## État
Fait : infra Compose, réseaux segmentés, nginx TLS, Keycloak, comptes de démo, Prometheus/Grafana
(scrape des 4 cibles), logs JSON ECS,
back-troc (US1/US2/US5, tests unitaires + intégration Testcontainers, image non-root, `demo-troc.sh`),
back-notif (US3/US4, idem, DLQ, `demo-notif.sh`),
CI : workflow réutilisable `_service-maven.yml` appelé par `back-troc.yml` et `back-notif.yml`.
Pipeline qualité et sécurité (PR #3, fusionnée le 2026-12-05) : gitleaks (`securite.yml`), SonarQube
(local + CI, quality gate verte), Trivy fs + image (0 active, T1 accepté), ZAP + démos de bout en bout
(`dast.yml`, vert en CI : 0 alerte élevée, alertes restantes propres à Keycloak), `docs/pipeline.md`,
`docs/indicateurs.md`, `docs/securite/resultats-scans.md`, `docs/api/openapi.yaml`.
Pièges CI connus :
- Maven Central renvoie 429 au-delà d'un certain volume : Trivy fs tourne en `--offline-scan` sur `~/.m2`
  (rempli par `dependency:go-offline`). Un 429 de Maven lui-même est transitoire : relancer le job.
- Un script lancé par la CI doit être exécutable dans Git : `git update-index --chmod=+x` (Windows ne
  l'enregistre pas).

À faire, par priorité :
1. Minikube, plan simplifié (2026-12-10) : manifestes simples dans `deploy/k8s/` (sans Kustomize), images
   construites par `minikube image build`, Secrets depuis `.env`, TLS par le certificat auto-signé, HPA sur
   back-troc, `scripts/deploy-k8s.sh`, securityContext + Pod Security restricted. **Annulés** : Argo CD, GHCR,
   cert-manager, Calico/NetworkPolicies, bac à sable Strimzi, Prometheus dans Kubernetes (l'observabilité
   reste démontrée dans Compose).
   Documents : `docs/experimentation/protocole.md` (a : CI/CD, b : Kafka dans Minikube), `docs/deploiement.md`.
   **Validé dans Minikube (2026-12-10)** : stack prête en 284 s, démos 14/14 et 16/16 (`CIBLE=k8s` pour
   `create-demo-users.sh` et `demo-troc.sh`), `pme` à 1 746 Mi (nœud 3 079 Mi), HPA 1 → 2 → 1,
   mise à jour progressive sans échec (pause `preStop` de 5 s), panne du pod unique = 25 s de coupure,
   redémarrage de Kafka sans perte (15 s, lag 0). Résultats dans `docs/deploiement.md` et le protocole (b).
   Pièges Minikube : les manifestes ne fixent pas le namespace (toujours `kubectl -n pme apply -f deploy/k8s/`,
   sinon tout part dans `default`) ; sous Windows, `minikube image build` exige `-f Dockerfile` et renvoie 0
   même en cas d'échec (le script vérifie l'image avec `minikube image ls`).
   Compose revalidé après le passage de nginx en 8080/8443 (2026-12-10) : démos 14/14 et 16/16,
   80 -> 301 HTTPS, 404 `application/problem+json`, HSTS. Ne pas pousser sans accord.
   **Poste à 7,9 Go de RAM, `.wslconfig` appliqué (Docker : 4,8 Gio, 4 processeurs)** :
   Minikube avec --memory=4096 --cpus=3. Dimensionner au plus juste
   (requests/limits des pods ; JVM Spring avec `-XX:MaxRAMPercentage` et limite ~384 Mi ; Kafka KRaft avec
   `KAFKA_HEAP_OPTS` réduit ; Keycloak avec heap réduite) ; Minikube sur le driver docker, pas de SonarQube
   en même temps ; montée en charge démontrée avec peu de réplicas (HPA 1 → 2).
2. Tests de charge JMeter (indicateur performance).
3. Tableau de bord Grafana.
4. Mini front HTML/JS servi par nginx (connexion Keycloak PKCE, liste et publication d'annonces) ;
   les scripts de démo montrent déjà les US de bout en bout.
5. Plan de remédiation ISO/IEC 27002 (dont `troc.annonce-masquee` et la suppression de `pme-tests`).
