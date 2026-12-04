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
cd services/back-troc && mvn verify   # tests unitaires + intégration (Testcontainers, Docker requis)
```
Poste de dev sous Windows + Git Bash : utiliser `MSYS_NO_PATHCONV=1` pour les chemins Linux passés à `docker exec`.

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

## État
Fait : infra Compose, réseaux segmentés, nginx TLS, Keycloak, comptes de démo.
À faire : back-troc (code + tests + CI, jamais commité jusqu'ici), back-notif, front React,
pipeline CI/CD complet (SonarCloud, Trivy, ZAP), Minikube + Argo CD, tests de charge JMeter, plan de remédiation.
