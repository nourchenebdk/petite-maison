# La Petite Maison de l'Épouvante — POC

Prototype de la plateforme `petitemaisonepouvante.com`. La fonctionnalité métier implémentée est le **troc communautaire avec notification des membres intéressés**.

## Architecture (local)

```
                 ┌─────────────── réseau "frontend" ───────────────┐
Internet ─HTTPS─▶│ nginx (reverse proxy, TLS) ──▶ front (React)    │
                 └──────┬──────────────────────────────────────────┘
                        │ /api, /auth
                 ┌──────▼──────────── réseau "backend" (interne) ─────┐
                 │ back-troc ──event──▶ Kafka ──▶ back-notif           │
                 │     └──────▶ PostgreSQL ◀──────┘                    │
                 │ Keycloak (OIDC)                                     │
                 └─────────────────────────────────────────────────────┘
                 réseau "monitoring" (interne) : Prometheus + Grafana
```

| Conteneur | Rôle | Réseaux | Exposé |
|---|---|---|---|
| nginx | Reverse proxy, TLS, en-têtes sécu, rate limiting | frontend | 80, 443 |
| keycloak | Authentification / autorisation OIDC | frontend, backend, monitoring | via nginx `/auth` |
| postgres | 1 instance, 1 base + 1 compte par service | backend | non |
| kafka | Broker d'événements (KRaft, sans Zookeeper) | backend | non |
| prometheus / grafana | Métriques | monitoring | Grafana : 127.0.0.1:3000 |
| back-troc | API troc (Spring Boot) : annonces, événements Kafka | frontend, backend, monitoring | via nginx `/api/troc` |
| back-notif | API notifications (Spring Boot) : centres d'intérêt, consommation Kafka | frontend, backend, monitoring | via nginx `/api/notifications` |
| front | *à venir* | | |

Les réseaux sont définis dans [`network.yaml`](network.yaml). `backend` et `monitoring` sont **internes** : ils n'ont aucune sortie Internet et nginx ne peut pas les joindre.

## Démarrage

Prérequis : Docker + Docker Compose v2.

```bash
./scripts/init-local.sh          # génère .env (mots de passe aléatoires) + certificat TLS
docker compose up -d --build    # construit back-troc et back-notif, démarre la stack
./scripts/create-demo-users.sh   # crée les comptes de démo dans Keycloak
./scripts/demo-troc.sh           # démo back-troc de bout en bout
./scripts/demo-notif.sh          # démo back-notif : centres d'intérêt et notifications
```

### Comptes de démo

Créés par `create-demo-users.sh` (e-mails `@demo.local`). Les mots de passe sont dans `.env` : `DEMO_MEMBRE_PASSWORD` pour les membres, `DEMO_MODERATEUR_PASSWORD` pour la modératrice. Le script supprime aussi les anciens comptes de démo s'ils existent, et peut être relancé sans risque.

| Compte | Rôle | Scénario |
|---|---|---|
| `nourchene` | membre | publie les annonces de troc |
| `alice` | membre | intéressée par les figurines : notifiée d'une annonce FIGURINE |
| `lilia` | membre | intéressée par les BD : **pas** notifiée d'une annonce FIGURINE |
| `emilie` | moderateur | masque les annonces (un simple membre reçoit 403) |

- Login Keycloak : https://localhost/auth/realms/petitemaison/account (certificat auto-signé : accepter l'avertissement)
- Grafana : http://localhost:3000

## back-troc

Service Spring Boot 3.5 (Java 21) qui porte US1 (publier une annonce), US2 (lister et consulter) et US5 (modérer).

| Méthode | Route | Rôle | Réponses |
|---|---|---|---|
| POST | `/api/troc/annonces` | membre | 201 + `Location`, 400, 401, 403 |
| GET | `/api/troc/annonces?categorie=&page=&taille=` | membre | 200 : annonces publiées, les plus récentes d'abord, 50 par page au maximum |
| GET | `/api/troc/annonces/{id}` | membre | 200, 404 si absente ou masquée |
| PATCH | `/api/troc/annonces/{id}/masquer` | moderateur | 200 (motif facultatif), 403, 404 |

- **Sécurité** : jetons JWT Keycloak dont la signature, l'émetteur et l'audience `pme-api` sont vérifiés ; toute autre route est refusée. L'auteur n'est exposé que par son pseudo.
- **Kafka** : après le commit en base, un événement est publié sur `troc.annonce-publiee` avec la catégorie pour clé et sans la description (minimisation RGPD).
- **Observabilité** : Actuator sur le port 8081 (sondes liveness et readiness, métriques Prometheus avec histogrammes pour le p95), jamais exposé par nginx ; logs JSON.
- **Tests** : `cd services/back-troc && ./mvnw verify` lance les tests unitaires, puis les tests d'intégration Testcontainers sur un vrai PostgreSQL et un vrai Kafka, puis vérifie que la couverture JaCoCo atteint au moins 80 %. Il faut Java 21 et Docker. La CI (`.github/workflows/back-troc.yml`) lance la même commande.

## back-notif

Service Spring Boot 3.5 (Java 21) qui porte US3 (centres d'intérêt) et US4 (notification des membres intéressés, sauf l'auteur).

| Méthode | Route | Rôle | Réponses |
|---|---|---|---|
| GET | `/api/notifications/interets` | membre | 200 : mes catégories suivies |
| PUT | `/api/notifications/interets` | membre | 200 (remplace l'ensemble), 400, 401, 403 |
| GET | `/api/notifications?page=&taille=` | membre | 200 : mes notifications, les plus récentes d'abord, 50 par page au maximum |
| PATCH | `/api/notifications/{id}/lue` | membre | 200, 404 si la notification n'est pas la mienne |

- **Kafka** : back-notif consomme `troc.annonce-publiee` et notifie chaque membre intéressé par la catégorie, sauf l'auteur. Un message relivré ne crée pas de doublon.
- **Fiabilité** : après 3 tentatives, ou immédiatement si le message est illisible ou incomplet, il part sur `troc.annonce-publiee.dlq` avec la cause dans ses en-têtes, sans bloquer les messages suivants.
- **Observabilité** : métrique `notifications_creees_total` par catégorie, métriques du listener Kafka, mêmes sondes et logs JSON que back-troc.
- **Tests** : `cd services/back-notif && ./mvnw verify`. Le test d'intégration produit les événements en JSON brut, comme back-troc, pour vérifier le contrat entre les deux services.

La CI des deux services passe par un même workflow réutilisable, `.github/workflows/_service-maven.yml`.

## Qualité et sécurité (CI/CD)

Processus complet, schéma et seuils : [`docs/pipeline.md`](docs/pipeline.md). Indicateurs mesurés : [`docs/indicateurs.md`](docs/indicateurs.md). Résultats des scans : [`docs/securite/resultats-scans.md`](docs/securite/resultats-scans.md).

| Contrôle | Où | Commande locale |
|---|---|---|
| Secrets (gitleaks) | `securite.yml`, chaque push | `docker run --rm -v "$PWD:/repo" zricethezav/gitleaks:v8.30.1 git /repo --redact` |
| Tests, couverture JaCoCo ≥ 80 %, SonarQube et sa quality gate | `_service-maven.yml`, job `qualite` | `./scripts/sonar-analyse.sh` |
| Trivy : dépendances, puis image Docker | `_service-maven.yml`, job `securite` | `./scripts/trivy-scan.sh fs back-troc` puis `image back-troc` |
| Tests de bout en bout et OWASP ZAP | `dast.yml`, pull request vers `main` | `./scripts/zap-scan.sh` (stack démarrée) |

SonarQube tourne en local à la demande (profil Compose `qualite`, http://localhost:9000, compte `admin` / `SONAR_ADMIN_PASSWORD`). Il lui faut environ 2,5 Go de mémoire : sur un poste à 8 Go, arrêtez le reste de la stack avant de le lancer. Sur un volume PostgreSQL créé avant l'ajout de SonarQube, créez sa base sans perte de données :

```bash
./scripts/init-local.sh                     # ajoute SONAR_DB_PASSWORD et SONAR_ADMIN_PASSWORD au .env existant
docker compose up -d postgres               # recrée le conteneur avec la nouvelle variable (volume conservé)
docker compose exec postgres sh /docker-entrypoint-initdb.d/init-db.sh   # idempotent
```

SonarQube embarque Elasticsearch, qui exige `vm.max_map_count` ≥ 262144. Sous Docker Desktop (WSL2), la valeur est déjà de 262144. Pour la vérifier : `wsl -d docker-desktop sysctl vm.max_map_count`. Sous Linux, si besoin : `sudo sysctl -w vm.max_map_count=262144`.

## Sécurité : règles appliquées

- **Aucun secret dans le code** : tout est dans `.env` (non versionné, généré aléatoirement). Le repo ne contient que `.env.example`.
- **Un seul point d'entrée** : nginx en HTTPS (TLS 1.2/1.3), redirection HTTP → HTTPS, HSTS, CSP, X-Frame-Options.
- **Rate limiting** sur `/api` et `/auth` (anti brute-force).
- **Keycloak** : politique de mot de passe (12 caractères min.), protection brute-force, PKCE pour le front, console d'admin non exposée.
- **Segmentation réseau** et **moindre privilège** : une base et un compte par service.
- **Conteneurs durcis** : `no-new-privileges`, limites mémoire, healthchecks.
