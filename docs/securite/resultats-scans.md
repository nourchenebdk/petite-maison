# Résultats des scans de qualité et de sécurité

Ce document est la base du plan de remédiation (§ 1.3 : « analyser les résultats des tests et les métriques collectées »).

**Ne figurent ici que des résultats réellement obtenus.** Un scan qui n'a pas encore tourné est marqué « en attente », sans résultat.

- **Date des mesures** : 5 décembre 2026.
- **Branche** : `feat/pipeline-securite`.
- **Lieu** : poste de développement local, sauf mention contraire.

Les mesures ISO/IEC 27002:2022 indiquées sont des **pistes à confirmer** lors de la rédaction du plan de remédiation.

## Synthèse

| Outil | Périmètre | Résultat | Statut |
|---|---|---|---|
| gitleaks 8.30.1 | Tout l'historique Git (33 commits analysés, toutes branches) | 0 secret | ✅ conforme |
| SonarQube 26.12 (quality gate « Petite Maison ») | back-troc, back-notif | Gate **en échec** sur la sécurité : 2 constats de gravité haute par service (règle `java:S4502`, CSRF désactivé). Couverture, duplication, maintenabilité et fiabilité conformes | ⚠️ décision attendue (S1) |
| Trivy 0.77.0 `fs` (dépendances Maven) | back-troc, back-notif | Avant correction : 17 vulnérabilités par service (7 CRITICAL, 10 HIGH). Après correction : **2 CRITICAL** par service (`spring-webmvc`) | ⚠️ 15 corrigées, 2 restantes (T1) |
| Trivy 0.77.0 `image` | Images Docker des deux services | — | ⏳ en attente (CI) |
| OWASP ZAP 2.17.1 (baseline + API) | https://localhost via nginx | — | ⏳ en attente (CI, pull request) |

**Pourquoi deux scans sont en attente.** Sur le poste de développement, l'antivirus (Avast, « analyse HTTPS ») intercepte les connexions TLS avec son propre certificat. Les conteneurs Docker ne reconnaissent pas ce certificat. Ils ne peuvent donc ni construire les images (Maven dans le conteneur) ni télécharger la base de Trivy. Ces deux scans tournent dans la CI GitHub Actions, que l'antivirus n'affecte pas. Leurs résultats seront reportés ici depuis les artifacts `trivy-<service>` et `rapports-zap`.

## 1. gitleaks : détection de secrets

| | |
|---|---|
| Commande | `docker run zricethezav/gitleaks:v8.30.1 git /repo --log-opts=--all --redact` (même scan que `.github/workflows/securite.yml`) |
| Périmètre | 33 commits, toutes branches, historique complet |
| Résultat | **0 secret** (`no leaks found`) |

Vérifications complémentaires faites avant de rendre le dépôt public :
- aucun fichier `.env`, `*.key`, `*.pem`, `*.p12` ou `*.jks` n'a jamais été commité ;
- aucun bloc `PRIVATE KEY` dans l'historique ;
- `.env.example` ne contient que des valeurs `change-me`.

Sur la copie de travail, gitleaks trouve bien des secrets dans `.env` et `infra/nginx/certs/tls.key`. C'est attendu : ces fichiers sont générés localement et ignorés par Git (vérifié avec `git check-ignore`).

**Piste ISO/IEC 27002:2022** : 5.17 (informations d'authentification), 8.4 (accès au code source), 8.28 (codage sécurisé).

## 2. SonarQube : analyse statique

Commande : `./scripts/sonar-analyse.sh` (SonarQube Community 26.12, mode MQR, quality gate « Petite Maison »). Mesures sur tout le code :

| Mesure | back-troc | back-notif | Seuil de la gate |
|---|---|---|---|
| Lignes de code (ncloc) | 832 | 888 | — |
| Couverture (lignes + branches, JaCoCo) | 100,0 % | 99,6 % | ≥ 80 % ✅ |
| Duplication | 0,0 % | 0,0 % | < 3 % ✅ |
| Dette technique (sqale_index) | 0 min | 0 min | — |
| Ratio de dette | 0,0 % | 0,0 % | — |
| Note de maintenabilité | A | A | A ✅ |
| Note de fiabilité | A | A | A ✅ |
| Note de sécurité | **D** | **D** | ≥ C (aucune vulnérabilité bloquante ou haute) ❌ |
| Security hotspots | 0 | 0 | — |
| **Quality gate** | **ÉCHEC** | **ÉCHEC** | |

### S1 — CSRF désactivé (`java:S4502`), gravité haute, 2 occurrences par service

- `back-troc` : `SecuriteConfig.java`, lignes 39 (chaîne Actuator) et 62 (chaîne API).
- `back-notif` : `SecuriteConfig.java`, lignes 40 et 64.

**Analyse.** Les deux chaînes de filtres Spring Security désactivent la protection CSRF. Cette protection défend une application qui authentifie par **cookie** : le navigateur renvoie le cookie automatiquement, y compris sur une requête forgée par un autre site. Ici, les deux chaînes sont sans état (`SessionCreationPolicy.STATELESS`) :
- l'API exige un jeton JWT dans l'en-tête `Authorization: Bearer`, qu'un navigateur n'ajoute jamais de lui-même ;
- la chaîne Actuator (port 8081) n'est joignable que sur le réseau interne et n'a pas de session.

Réactiver la protection casserait l'API (jeton CSRF exigé sur POST, PUT et PATCH) sans réduire de risque. **Constat jugé non exploitable dans cette architecture**, sous une condition : l'authentification reste par en-tête. Si le front passait à des cookies (pattern BFF, par exemple), il faudrait réactiver CSRF.

**Traitement : décision attendue du Lead Developer** (non tranché, rien n'est masqué à ce jour). Options :
1. Accepter le constat dans le code (`@SuppressWarnings("java:S4502")` avec la justification ci-dessus), visible en revue de code.
2. Garder la gate en échec tant que le constat n'est pas traité.
3. Ajuster la condition de sécurité de la gate (déconseillé : elle laisserait passer d'autres vulnérabilités hautes).

**Piste ISO/IEC 27002:2022** : 8.28 (codage sécurisé), 8.26 (exigences de sécurité des applications), 8.25 (cycle de développement sécurisé : décision tracée).

## 3. Trivy : dépendances Maven (`fs`)

Commande : `./scripts/trivy-scan.sh fs services/<service> <service>-fs` (HIGH et CRITICAL rapportées ; seuil bloquant : CRITICAL avec correctif publié). Résultats identiques pour les deux services, qui partagent les mêmes dépendances Spring Boot.

### Avant correction : 17 vulnérabilités par service (7 CRITICAL, 10 HIGH)

| Bibliothèque | Version | Corrigée en | Gravité | CVE |
|---|---|---|---|---|
| tomcat-embed-core | 10.1.55 | 10.1.56 à 10.1.59 | 5 CRITICAL, 1 HIGH | CVE-2026-55276, -65182, -65637, -65905, -68525 ; CVE-2026-53404 |
| spring-webmvc | 6.2.19 | 7.0.9 | 2 CRITICAL | CVE-2026-47884, CVE-2026-47890 |
| jackson-core, jackson-databind | 2.21.4 | 2.21.7 | 5 HIGH (déni de service) | CVE-2026-89407, -89425, -68497, -91776, -91777 |
| postgresql (pilote JDBC) | 42.7.11 | 42.7.12 | 1 HIGH | CVE-2026-54291 |
| lz4-java (via kafka-clients) | 1.10.1 | 1.11.4 | 1 HIGH | CVE-2026-106451 |
| snappy-java (via kafka-clients) | 1.1.10.5 | 1.1.10.9 | 2 HIGH | CVE-2026-108106, CVE-2026-93451 |

**Cause.** Spring Boot 3.5.16 est la dernière version de la branche 3.5, dont le support open source est terminé. Ses versions gérées ne reçoivent plus ces correctifs.

**Correction appliquée** (commit « sécurité : correctifs des dépendances vulnérables ») :
- versions corrigées forcées dans les deux `pom.xml` : `tomcat.version`, `jackson-bom.version`, `postgresql.version`, et `dependencyManagement` pour lz4-java et snappy-java ;
- les tests unitaires et d'intégration restent verts et la couverture est inchangée.

### Après correction : 2 CRITICAL par service

#### T1 — `spring-webmvc` 6.2.19 : CVE-2026-47884 et CVE-2026-47890 (CRITICAL, correctif publié en 7.0.9 uniquement)

| CVE | Condition d'exploitation | Notre code |
|---|---|---|
| CVE-2026-47884 | Utilisation de `XsltView` (SSRF, exécution de code) | Aucune vue XSLT : API JSON uniquement |
| CVE-2026-47890 | Server-Sent Events avec fragments de vue | Aucun SSE |

**Analyse.** Les deux vulnérabilités ne sont **pas exploitables** dans les services actuels. Le seul correctif est Spring Framework 7, donc Spring Boot 4 : c'est une **migration majeure**, et non une montée de version de correctif. Le seuil Trivy (CRITICAL corrigeable) fait donc échouer le job `securite` de la CI.

**Traitement : décision attendue.** Options :
1. Migrer vers Spring Boot 4 (correctif durable ; à planifier, impact sur tout le code Spring et les tests).
2. Accepter temporairement le risque, de façon tracée : fichier `.trivyignore` avec la justification et une date d'expiration, ou document VEX. Revue à chaque nouvelle CVE.
3. Laisser le job en échec jusqu'à la migration.

**Piste ISO/IEC 27002:2022** : 8.8 (gestion des vulnérabilités techniques), 5.21 (sécurité dans la chaîne d'approvisionnement TIC), 8.32 (gestion des changements, pour la migration).

## 4. Trivy : images Docker (`image`) — en attente

Tourne dans le job `securite` de `_service-maven.yml` à chaque push. Le résultat sera reporté depuis les artifacts `trivy-back-troc` et `trivy-back-notif` (fichiers `*-image.txt`).

Piste ISO/IEC 27002:2022 : 8.8, 8.9 (gestion de la configuration : image JRE minimale, utilisateur non-root).

## 5. OWASP ZAP : scan dynamique — en attente

Tourne dans `.github/workflows/dast.yml` sur chaque pull request vers `main` :
- baseline sur la page de connexion Keycloak ;
- scan actif authentifié des routes de `docs/api/openapi.yaml`.

Le résultat sera reporté depuis l'artifact `rapports-zap`.

Piste ISO/IEC 27002:2022 : 8.29 (tests de sécurité dans le développement et l'acceptation), 8.26.

## 6. Constats hors scan, à reprendre dans la remédiation

| Réf. | Constat | Risque | Piste de traitement | Piste ISO/IEC 27002:2022 |
|---|---|---|---|---|
| A1 | Client Keycloak `pme-tests` : flux « Resource Owner Password Credentials » (le mot de passe de l'utilisateur transite par le client), jetons de 15 min | Flux déconseillé par OAuth 2.1 ; jeton plus long qu'en usage normal | Client de test réservé au développement et à la recette (démos, ZAP, JMeter). **À supprimer en production** : seul le client public `pme-front` (code + PKCE) reste | 5.17, 8.5 (authentification sécurisée), 8.31 (séparation des environnements) |
| A2 | Annonce masquée encore visible dans les notifications déjà créées | Titre inapproprié toujours affiché | Événement `troc.annonce-masquee` consommé par back-notif | 5.34 (protection des données personnelles), 8.26 |
| A3 | Images d'outils de la CI (gitleaks, Trivy, ZAP) et actions GitHub | Chaîne d'approvisionnement | Images déjà figées par empreinte SHA-256. À faire : figer aussi les actions GitHub par SHA de commit et activer Dependabot ou Renovate | 5.21, 8.8 |
