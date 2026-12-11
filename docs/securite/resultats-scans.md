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
| SonarQube 26.12 (quality gate « Petite Maison ») | back-troc, back-notif | 1re analyse : gate en échec sur la sécurité (2 constats `java:S4502` par service). Après décision S1 : **gate verte** pour les deux services | ✅ conforme (S1 accepté) |
| Trivy 0.77.0 `fs` (dépendances Maven) | back-troc, back-notif | Avant correction : 17 vulnérabilités par service (7 CRITICAL, 10 HIGH). Après correction : 2 CRITICAL par service (`spring-webmvc`), **acceptées temporairement** jusqu'au 31/01/2027. 0 vulnérabilité active | ✅ conforme (15 corrigées, T1 accepté) |
| Trivy 0.77.0 `image` | Images Docker des deux services (Ubuntu 24.04 + JRE 21 + JAR) | OS : 0 HIGH/CRITICAL (136 paquets). JAR : 0 active, 2 CRITICAL acceptées (T1, mêmes CVE que fs) | ✅ conforme |
| OWASP ZAP 2.17.1 (baseline + API) | https://localhost via nginx | Baseline : 0 élevé, 5 moyen, 4 faible, toutes venant de Keycloak. API : 0 élevé, 0 moyen, 0 faible (1er scan : 4 faibles, dues aux 502 de nginx). Aucune erreur 5xx des services | ✅ conforme (seuil : 0 élevé) |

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

Commande : `./scripts/sonar-analyse.sh` (SonarQube Community 26.12, mode MQR, quality gate « Petite Maison »). Mesures sur tout le code, avant et après la décision S1 :

| Mesure | back-troc | back-notif | Seuil de la gate |
|---|---|---|---|
| Lignes de code (ncloc) | 851 | 907 | — |
| Couverture (lignes + branches, JaCoCo) | 100,0 % | 99,6 % | ≥ 80 % ✅ |
| Duplication | 0,0 % | 0,0 % | < 3 % ✅ |
| Dette technique (sqale_index) | 0 min | 0 min | — |
| Ratio de dette | 0,0 % | 0,0 % | — |
| Note de maintenabilité | A | A | A ✅ |
| Note de fiabilité | A | A | A ✅ |
| Note de sécurité, 1re analyse | **D** (2 hautes) | **D** (2 hautes) | ≥ C ❌ |
| Note de sécurité, après décision S1 | A | A | ≥ C ✅ |
| Security hotspots | 0 | 0 | — |
| **Quality gate** | 1re analyse : ÉCHEC → **PASSED** | 1re analyse : ÉCHEC → **PASSED** | |

Le nombre de lignes de code augmente de 19 par service (832 → 851, 888 → 907). Cela correspond aux 2 annotations `@SuppressWarnings` et aux correctifs de dépendances ajoutés au `pom.xml`, que Sonar analyse aussi (XML : 195 lignes pour back-troc). Les commentaires ne sont pas comptés.

### S1 — CSRF désactivé (`java:S4502`), gravité haute, 2 occurrences par service

- `back-troc` : `SecuriteConfig.java`, lignes 39 (chaîne Actuator) et 62 (chaîne API).
- `back-notif` : `SecuriteConfig.java`, lignes 40 et 64.

**Analyse.** Les deux chaînes de filtres Spring Security désactivent la protection CSRF. Cette protection défend une application qui authentifie par **cookie** : le navigateur renvoie le cookie automatiquement, y compris sur une requête forgée par un autre site. Ici, les deux chaînes sont sans état (`SessionCreationPolicy.STATELESS`) :
- l'API exige un jeton JWT dans l'en-tête `Authorization: Bearer`, qu'un navigateur n'ajoute jamais de lui-même ;
- la chaîne Actuator (port 8081) n'est joignable que sur le réseau interne et n'a pas de session.

Réactiver la protection casserait l'API (jeton CSRF exigé sur POST, PUT et PATCH) sans réduire de risque. **Constat jugé non exploitable dans cette architecture**, sous une condition : l'authentification reste par en-tête. Si le front passait à des cookies (pattern BFF, par exemple), il faudrait réactiver CSRF.

**Traitement : constat accepté** (décision du Lead Developer, 5 décembre 2026).

Il n'y a pas de vecteur CSRF dans cette architecture. L'API est sans état, le jeton passe dans l'en-tête `Authorization: Bearer` et aucun cookie n'est utilisé. C'est la recommandation de l'OWASP (*CSRF Prevention Cheat Sheet*) : une API qui n'authentifie que par un jeton envoyé explicitement en en-tête n'a pas besoin de jeton anti-CSRF.

Le constat est accepté **dans le code**, à l'endroit concerné, pour rester visible en revue :
- les deux chaînes de filtres de chaque `SecuriteConfig` portent `@SuppressWarnings("java:S4502")` ;
- un commentaire donne la justification et la condition de réexamen.

La condition de sécurité de la quality gate n'est pas assouplie : toute autre vulnérabilité haute ou bloquante continue de faire échouer la CI.

**Condition de réexamen** : réactiver CSRF si l'authentification passe un jour par cookie (front en pattern BFF, session serveur).

**Piste ISO/IEC 27002:2022** : 8.28 (codage sécurisé), 8.26 (exigences de sécurité des applications), 8.25 (cycle de développement sécurisé : décision tracée).

## 3. Trivy : dépendances Maven (`fs`)

Commande : `./scripts/trivy-scan.sh fs <service>` (HIGH et CRITICAL rapportées, risques acceptés compris ; seuil bloquant : CRITICAL avec correctif publié, hors risque accepté non expiré). Résultats identiques pour les deux services, qui partagent les mêmes dépendances Spring Boot.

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

### Après correction : 2 CRITICAL par service, acceptées temporairement (0 active)

#### T1 — `spring-webmvc` 6.2.19 : CVE-2026-47884 et CVE-2026-47890 (CRITICAL, correctif publié en 7.0.9 uniquement)

| CVE | Condition d'exploitation | Notre code |
|---|---|---|
| CVE-2026-47884 | Utilisation de `XsltView` (SSRF, exécution de code) | Aucune vue XSLT : API JSON uniquement |
| CVE-2026-47890 | Server-Sent Events avec fragments de vue | Aucun SSE |

**Analyse.** Les deux vulnérabilités ne sont **pas exploitables** dans les services actuels (vérifié : aucune occurrence de `XsltView`, `SseEmitter` ou `text/event-stream` dans le code). Le seul correctif est Spring Framework 7, donc Spring Boot 4 : c'est une **migration majeure**, et non une montée de version de correctif.

**Traitement : risque accepté temporairement, de façon tracée** (ISO/IEC 27001:2022, § 6.1.3 « traitement des risques » et § 8.3).

| Élément du traitement | Valeur |
|---|---|
| Risque | Exécution de code ou SSRF (CVE-2026-47884), corruption de flux (CVE-2026-47890) dans `spring-webmvc` 6.2.19 |
| Vraisemblance | Très faible : les conditions d'exploitation (vue XSLT, SSE) n'existent pas dans le code |
| Impact si la condition apparaissait | Élevé (exécution de code sur un service exposé via nginx) |
| Option de traitement retenue | **Acceptation temporaire** (risque résiduel), en attendant la **modification** (migration) |
| Propriétaire du risque, décision | Lead Developer, 5 décembre 2026 |
| Échéance | **31 janvier 2027** |
| Traçabilité | `services/back-troc/.trivyignore` et `services/back-notif/.trivyignore`, avec une justification par CVE et `exp:2027-01-31`. Les rapports Trivy affichent toujours les deux CVE, marquées comme supprimées (`--show-suppressed`) |
| Mesures compensatoires | Aucune vue XSLT ni SSE ne doit être ajoutée avant la migration (vérifiable en revue de code) ; seul nginx est exposé (rate limiting, TLS) ; chaque route exige un jeton valide |
| Contrôle automatique | Trivy relit l'exception à chaque push. Le 1er février 2027, elle expire : la CI échoue de nouveau tant que la migration n'est pas faite ou que la décision n'est pas renouvelée explicitement |

Toute **nouvelle** vulnérabilité CRITICAL corrigeable reste bloquante : l'exception ne vise que ces deux CVE, nommément.

#### Remédiation prioritaire R1 — migration vers Spring Boot 4 (Spring Framework 7)

| | |
|---|---|
| Objectif | Corriger T1 durablement, revenir sur une branche maintenue de Spring Boot et retirer les versions forcées (Tomcat, Jackson, pilote PostgreSQL, lz4-java, snappy-java) et les deux `.trivyignore` |
| Échéance | Avant le 31 janvier 2027 (expiration de l'acceptation) |
| Périmètre mesuré | back-troc : 22 classes, 8 classes de test ; back-notif : 24 classes, 9 classes de test |
| Changements attendus | **Jackson 3** (nouveaux packages `tools.jackson`, 5 fichiers par service, dont le JSON du contrat Kafka et les réponses d'erreur) ; **Spring Security 7** (9 fichiers par service, DSL déjà en lambdas, donc peu d'écart) ; **Spring Kafka 4** (3 fichiers par service : producteur, consommateur, réessais et DLQ) ; **Hibernate 7 / Jakarta Persistence 3.2** (1 à 2 entités) ; Testcontainers 2 (modules renommés, 1 test d'intégration par service) ; starters Spring Boot renommés dans les `pom.xml` |
| Risque principal | Le format JSON de l'événement `troc.annonce-publiee` doit rester identique entre les deux services. Les tests d'intégration le vérifient déjà (producteur JSON brut côté back-notif) |
| Effort estimé | Environ 2 jours par service (migration et correction des tests), plus 1 jour de CI, de vérification Trivy et Sonar et de démo de bout en bout, soit **environ 5 jours** pour un développeur |
| Ordre | back-notif d'abord (consommateur : il valide la compatibilité du contrat avec back-troc encore en 3.5), puis back-troc, chacun sur sa branche, CI verte obligatoire |
| Critère de fin | Trivy fs et image sans exception active, quality gate verte, `demo-troc.sh` et `demo-notif.sh` verts, `.trivyignore` supprimés |

**Piste ISO/IEC 27002:2022** : 8.8 (gestion des vulnérabilités techniques), 5.21 (sécurité dans la chaîne d'approvisionnement TIC), 8.32 (gestion des changements, pour la migration).

## 4. Trivy : images Docker (`image`)

Commande : `docker compose build` puis `./scripts/trivy-scan.sh image <service>` (même scan que le job `securite` de `_service-maven.yml`, qui construit l'image avec le tag `ci`).

| Couche | back-troc | back-notif |
|---|---|---|
| Système (`eclipse-temurin:21-jre-noble`, Ubuntu 24.04, 136 paquets) | 0 HIGH, 0 CRITICAL | 0 HIGH, 0 CRITICAL |
| Application (`app.jar`, dépendances embarquées) | 0 active ; 2 CRITICAL acceptées (T1) | 0 active ; 2 CRITICAL acceptées (T1) |
| **Seuil (CRITICAL corrigeable hors risque accepté)** | **conforme** | **conforme** |

Le scan de l'image confirme celui des dépendances : les versions forcées (Tomcat, Jackson, pilote PostgreSQL, lz4-java, snappy-java) sont bien celles embarquées dans le JAR livré. L'image d'exécution ne contient qu'un JRE (ni JDK, ni Maven, ni sources) et tourne avec un utilisateur non-root (uid 10001).

Piste ISO/IEC 27002:2022 : 8.8, 8.9 (gestion de la configuration : image JRE minimale, utilisateur non-root).

## 5. OWASP ZAP : scan dynamique

Commande : `./scripts/zap-scan.sh`, ZAP 2.17.1, à travers nginx en HTTPS. Le même script tourne dans `.github/workflows/dast.yml` sur chaque pull request vers `main`. Deux scans :
- **baseline** (passif) sur la page de connexion Keycloak, seule page HTML servie tant que le front n'existe pas ;
- **API** (actif) sur les 8 routes de `docs/api/openapi.yaml`, authentifié avec le jeton de `nourchene` (rôle membre).

Avant ZAP, les tests de bout en bout passent : `demo-troc.sh` (14 critères) et `demo-notif.sh` (16 critères), tous « OK ».

### Avant / après

Le nombre d'alertes compte les alertes distinctes (règle × type de constat), pas leurs occurrences.

| Scan | Élevé | Moyen | Faible | Info |
|---|---|---|---|---|
| Baseline, 1er scan | 0 | 5 | 7 | 6 |
| Baseline, **après corrections** | **0** | 5 | **4** | 6 |
| API, 1er scan | 0 | 0 | 4 | 2 |
| API, **après corrections** | **0** | **0** | **0** | 2 |

Seuil bloquant (risque élevé) : conforme à chaque scan. Après corrections, **toutes les alertes restantes viennent de Keycloak** (voir plus bas). Les 2 informatives de l'API sont normales : réponses non mises en cache (`no-store`) et réponses 4xx aux entrées invalides envoyées par ZAP.

### Corrections faites

| Alerte ZAP | Cause réelle | Correction |
|---|---|---|
| 100000 « Server Error » (13 occurrences) et 100001 « Unexpected Content-Type » (14) | **Aucune ne venait des services.** Ce sont toutes des **502 de nginx**, avec une page HTML, sur des adresses hors API : `/`, `/api`, `/api/troc`, des chemins aléatoires, et des sondes de métadonnées cloud (`/latest/meta-data/`, `/computeMetadata/v1/`…). Ces adresses tombaient dans `location /`, qui renvoie vers le front, pas encore livré | nginx répond **404 `application/problem+json`** à toute adresse inconnue sous `/api` et, tant que le front n'existe pas, à toute autre adresse. Plus aucune page HTML ni aucun 5xx |
| 10035 « HSTS Multiple Header Entries » | HSTS posé par nginx **et** par l'amont (Spring Security, Keycloak) | nginx seul pose HSTS ; celui de l'amont est masqué (`proxy_hide_header`) |
| 90004 « Cross-Origin-Resource-Policy » | En-tête absent | `Cross-Origin-Resource-Policy: same-origin` sur toutes les réponses |
| 10063 « Permissions Policy Header Not Set » | En-tête absent | `Permissions-Policy` (caméra, micro, géolocalisation, paiement, USB désactivés) |
| 10055 « CSP: Failure to Define Directive with No Fallback » (CSP de nginx) | `base-uri` et `form-action` n'héritent pas de `default-src` | Ajoutées à la CSP de nginx. L'alerte ne porte plus que sur la CSP de Keycloak |

**Entrées malformées.** Pendant le scan actif, les routes de l'API ont toujours répondu 400, 403 ou 404, jamais 500. Une vérification manuelle de 20 entrées malformées confirme 400 ProblemDetail à chaque fois : UUID invalide, JSON tronqué ou vide, tableau au lieu d'objet, énumération inconnue, page non numérique, négative ou en débordement d'entier, valeurs nulles. Le gestionnaire d'erreurs des deux services couvrait déjà ces cas. **31 tests unitaires** (classe `EntreesMalformees`, 15 dans back-troc et 16 dans back-notif) figent maintenant ce comportement contre la régression. Le Content-Type `text/plain` donne 415.

**Spécification OpenAPI.** Elle déclarait déjà `application/problem+json` pour toutes les réponses d'erreur, et les erreurs réelles de l'API ont ce type. Elle n'avait pas besoin d'être modifiée.

### Alertes restantes, propres à Keycloak

| Alerte (risque) | Constat | Analyse | Piste de remédiation (réglage) | Piste ISO/IEC 27002:2022 |
|---|---|---|---|---|
| 10055 CSP : `script-src` et `style-src unsafe-inline`, directive joker, absence de repli (moyen) | La CSP par défaut de Keycloak est `frame-src 'self'; frame-ancestors 'self'; object-src 'none';`. Sans `default-src` ni `script-src`, ZAP considère que tout script ou style est autorisé | Protège déjà du clickjacking et des plugins, mais pas des scripts injectés. Le risque XSS reste théorique : les pages de connexion sont des thèmes Keycloak, sans contenu saisi par les utilisateurs | Durcir la CSP du realm : *Realm settings → Security defenses → Headers → Content-Security-Policy*, ou dans le realm JSON `browserSecurityHeaders.contentSecurityPolicy`. Par exemple : `default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; frame-src 'self'; frame-ancestors 'self'; object-src 'none'; base-uri 'self'; form-action 'self'`. **À tester** sur les thèmes de connexion et de compte, qui peuvent exiger des styles en ligne | 8.26 (exigences de sécurité des applications), 8.9 (gestion de la configuration) |
| 10202 Absence de jeton anti-CSRF (moyen) | Le formulaire de connexion ne contient pas de champ caché « CSRF » reconnu par ZAP | **Faux positif.** Keycloak lie le formulaire à la session d'authentification : l'URL d'envoi porte `session_code`, `execution` et `tab_id`, à usage unique, vérifiés avec le cookie `AUTH_SESSION_ID`. Un formulaire forgé ailleurs est rejeté | Aucune action. Le constat est documenté ici ; à revérifier à chaque montée de version de Keycloak | 8.26, 8.5 (authentification sécurisée) |
| 10054 Cookies `SameSite=None` (faible) | `AUTH_SESSION_ID`, `KC_RESTART`, `KC_AUTH_SESSION_HASH` | Choix de Keycloak, pour que les flux OIDC fonctionnent entre sites (redirections, iframe de session). Les cookies sont `Secure` et de courte durée (60 s pour `KC_AUTH_SESSION_HASH`). Ici, front et Keycloak sont sur la même origine | Keycloak 26 n'offre pas de réglage dans le realm. Piste à tester : réécrire l'attribut dans nginx (`proxy_cookie_flags ~ samesite=lax`), possible parce que front et Keycloak partagent l'origine `https://localhost`. À valider sur le parcours de connexion du front | 8.5, 8.26 |
| 10010 Cookie sans `HttpOnly` (faible) | `KC_AUTH_SESSION_HASH` | **Voulu par Keycloak** : ce cookie est lu par le script de la page de connexion pour détecter un changement de session entre onglets. Il contient une empreinte, pas l'identifiant de session (qui, lui, est `HttpOnly`) | Aucune action (comportement du produit) ; à suivre dans les notes de version de Keycloak | 8.5 |
| 90004 `Cross-Origin-Opener-Policy` et `Cross-Origin-Embedder-Policy` absents (faible) | Pages de Keycloak | Isolation inter-origines non demandée | `Cross-Origin-Opener-Policy: same-origin` dans `entetes-communs.conf`, **à tester** avec le flux de connexion du front (pas de fenêtre popup prévue). `Cross-Origin-Embedder-Policy: require-corp` est déconseillé : il bloquerait des ressources sans bénéfice ici | 8.26 |

**Traitement proposé.** Ces réglages touchent le comportement de connexion. Il faut les essayer avec le mini front HTML/JS, qui n'existe pas encore. Ils sont donc reportés au plan de remédiation (R2 « durcissement des en-têtes et de la CSP de Keycloak »), avec un test du parcours de connexion comme critère de fin. Aucun n'est de risque élevé.

Piste ISO/IEC 27002:2022 pour le scan lui-même : 8.29 (tests de sécurité dans le développement et l'acceptation).

## 6. Constats hors scan, à reprendre dans la remédiation

| Réf. | Constat | Risque | Piste de traitement | Piste ISO/IEC 27002:2022 |
|---|---|---|---|---|
| A1 | Client Keycloak `pme-tests` : flux « Resource Owner Password Credentials » (le mot de passe de l'utilisateur transite par le client), jetons de 15 min | Flux déconseillé par OAuth 2.1 ; jeton plus long qu'en usage normal | Client de test réservé au développement et à la recette (démos, ZAP, JMeter). **À supprimer en production** : seul le client public `pme-front` (code + PKCE) reste | 5.17, 8.5 (authentification sécurisée), 8.31 (séparation des environnements) |
| A2 | Annonce masquée encore visible dans les notifications déjà créées | Titre inapproprié toujours affiché | Événement `troc.annonce-masquee` consommé par back-notif | 5.34 (protection des données personnelles), 8.26 |
| A3 | Images d'outils de la CI (gitleaks, Trivy, ZAP) et actions GitHub | Chaîne d'approvisionnement | Images déjà figées par empreinte SHA-256. À faire : figer aussi les actions GitHub par SHA de commit et activer Dependabot ou Renovate | 5.21, 8.8 |
| A4 | Keycloak démarré en mode `start-dev` (Compose et Minikube) | Mode développement : configuration recompilée au démarrage, réglages de dev, système de fichiers du conteneur inscriptible (`readOnlyRootFilesystem: false`, seule exception du namespace `pme`) | En production : image dérivée construite avec `kc.sh build` (base de données, santé, métriques figées dans l'image), démarrage `start --optimized`, `KC_HOSTNAME` strict, système de fichiers en lecture seule | 8.9 (gestion de la configuration), 8.31 (séparation des environnements) |
| A5 | Kafka en `PLAINTEXT` dans le cluster, sans authentification ni ACL | Tout pod du namespace (ou tout conteneur du réseau `backend` dans Compose) peut lire ou publier des événements, dont `auteurId` (identifiant pseudonyme) ; aggravé dans Minikube par l'absence de NetworkPolicy (A6) | Dans Compose, seul le réseau interne `backend` joint Kafka. En production : NetworkPolicy (A6), puis listeners TLS, authentification SASL (SCRAM-SHA-512 ou mTLS) par service, ACL par topic (back-troc écrit `troc.annonce-publiee`, back-notif le lit et écrit la DLQ) | 8.20 (sécurité des réseaux), 8.24 (cryptographie), 5.15 (contrôle d'accès) |
| A6 | Pas de cloisonnement réseau dans Kubernetes : aucune NetworkPolicy dans le namespace `pme` (Minikube démarré sans CNI qui les applique) | Dans Compose, `network.yaml` empêche nginx de joindre PostgreSQL et Kafka. Dans Minikube, tout pod du namespace peut joindre tout autre pod : un nginx compromis atteindrait directement la base | Accepté pour le POC (plan simplifié du 2026-12-10, poste à 7,9 Go). Remédiation : démarrer Minikube avec le CNI Calico (`--cni=calico`), puis des NetworkPolicies qui reproduisent `network.yaml` : refus par défaut en entrée et en sortie, DNS autorisé, nginx vers Keycloak et les deux services, services vers PostgreSQL, Kafka et Keycloak (JWKS), Keycloak vers PostgreSQL, Prometheus vers les ports de métriques. Contrôle : vérifier qu'un flux interdit (nginx vers `postgres:5432`) est bloqué | 8.20 (sécurité des réseaux), 8.22 (cloisonnement des réseaux) |
