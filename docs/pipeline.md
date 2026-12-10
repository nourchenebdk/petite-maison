# Processus CI/CD — La Petite Maison de l'Épouvante

Ce document décrit le chemin d'une modification de code, du poste du développeur jusqu'à la production. Pour chaque étape, il précise l'outil utilisé, l'indicateur suivi et le seuil qui bloque la livraison.

Hébergement : tout est local, sans fournisseur cloud. Le développement tourne sous Docker Compose, l'intégration continue sur GitHub Actions, la recette sur Kubernetes local (Minikube), déployée par `scripts/deploy-k8s.sh`.

## 1. Schéma du processus, du poste à la production

Chaque étape porte l'un de trois statuts :

| Statut | Signification | Dans le schéma |
|---|---|---|
| **Automatisé en CI** | Lancé par GitHub Actions, bloque le merge s'il échoue | trait plein, fond vert |
| **Scripté** | Lancé à la main par une commande, `scripts/deploy-k8s.sh` le plus souvent, reproductible | trait plein, fond bleu |
| **Cible production, non implémentée** | Décrit, nécessaire en production, hors du périmètre du POC | pointillés, fond gris |

```mermaid
flowchart LR
    subgraph DEV["1. Poste du développeur"]
        direction TB
        D1["Code + tests<br/>./mvnw verify"] --> D2["SonarQube local<br/>sonar-analyse.sh"]
        D2 --> D3["git push<br/>branche feat/*"]
    end

    subgraph CI["2. CI : GitHub Actions, à chaque push"]
        direction TB
        S1["gitleaks<br/>secrets, tout l'historique"]
        Q1["Maven : tests unitaires<br/>+ intégration Testcontainers"] --> Q2["JaCoCo ≥ 80 %<br/>+ quality gate SonarQube"]
        T1["Trivy fs<br/>dépendances"] --> T2["docker build<br/>+ Trivy image"]
    end

    subgraph PR["3. Pull request vers main"]
        direction TB
        P1["Stack Compose<br/>tests de bout en bout US1 à US5"] --> P2["OWASP ZAP<br/>baseline + API"]
        P2 --> P3["Revue de code<br/>checks verts, merge"]
    end

    subgraph REC["4. Recette : Minikube (deploy-k8s.sh)"]
        direction TB
        R1["Images construites<br/>minikube image build"] --> R2["Secrets (.env), ConfigMaps,<br/>manifestes, Pod Security restricted"]
        R2 --> R3["Démos de bout en bout<br/>dans le cluster"]
        R3 --> R4["Charge (HPA 1 → 2)<br/>disponibilité, kubectl top"]
    end

    subgraph PROD["5. Production (cible)"]
        direction TB
        C1["Registre d'images privé<br/>tag = SHA du commit, signé"] --> C2["Déploiement automatisé<br/>sur le cluster de production"]
        C2 --> C3["Validation manuelle<br/>puis mise en service"]
        C3 --> C4["Exploitation : Prometheus,<br/>Grafana, alertes, logs ECS"]
    end

    D3 --> S1 & Q1 & T1
    S1 & Q2 & T2 --> P1
    P3 --> R1
    R4 -->|"recette validée"| C1

    classDef ci fill:#dff3e4,stroke:#2e7d32,color:#1b3d20
    classDef script fill:#e1ecfb,stroke:#1f5fbf,color:#14325f
    classDef cible fill:#f2f2f2,stroke:#888,stroke-dasharray: 5 5,color:#444
    class S1,Q1,Q2,T1,T2,P1,P2 ci
    class D1,D2,D3,P3,R1,R2,R3,R4 script
    class C1,C2,C3,C4 cible
```

**Lecture du schéma.** Un push sur n'importe quelle branche lance trois contrôles indépendants :
- les secrets (gitleaks) ;
- la qualité de chaque service modifié (tests, couverture, SonarQube) ;
- la sécurité de chaque service modifié (Trivy sur les dépendances, puis sur l'image).

Une pull request vers `main` lance en plus la plateforme complète, ses tests de bout en bout et le scan dynamique ZAP. Le merge n'a lieu que si tous les checks sont verts et après revue.

Après le merge, `./scripts/deploy-k8s.sh` déploie la recette sur Minikube. Il construit les images dans le cluster, crée les Secrets depuis `.env` et applique les manifestes. Il rejoue ensuite les démos de bout en bout. Ses sous-commandes `charge`, `disponibilite` et `mesures` produisent les preuves de montée en charge, de disponibilité et de consommation.

### Étapes par statut

| # | Étape | Statut | Commande ou outil |
|---|---|---|---|
| 1 | Tests, couverture, analyse locale | Scripté | `./mvnw verify`, `scripts/sonar-analyse.sh` |
| 2 | Secrets, tests, couverture, quality gate, Trivy fs et image | Automatisé en CI | `securite.yml`, `_service-maven.yml` |
| 3 | Bout en bout, ZAP, revue | Automatisé en CI (revue humaine) | `dast.yml` |
| 4a | Construction des images de recette | Scripté | `deploy-k8s.sh` (`minikube image build`) |
| 4b | Déploiement de la recette (Secrets, ConfigMaps, manifestes) | Scripté | `deploy-k8s.sh` |
| 4c | Démos de bout en bout dans le cluster | Scripté | `deploy-k8s.sh demos` |
| 4d | Montée en charge, disponibilité, consommation | Scripté | `deploy-k8s.sh charge`, `disponibilite`, `mesures` |
| 4e | Tests de charge JMeter | Scripté (à venir) | JMeter sur Minikube |
| 5a | Publication des images dans un registre privé (tag = SHA, signature) | Cible, non implémentée | ex. Harbor auto-hébergé + cosign |
| 5b | Déploiement automatisé en production après validation | Cible, non implémentée | ex. job GitHub Actions sur runner auto-hébergé, ou GitOps |
| 5c | Exploitation : métriques, alertes, logs | Démontré dans Compose ; cible en production | Prometheus, Grafana, logs ECS |

**Pourquoi la production reste une cible.** Le POC n'a qu'un seul cluster local, sans registre et sans fournisseur cloud. Les images de recette sont donc construites directement dans Minikube et ne sont jamais publiées. En production, l'image testée en CI doit être celle qui est déployée : on la publie une fois, identifiée par le SHA du commit, et on la promeut de la recette à la production sans la reconstruire. C'est ce que décrivent les étapes 5a et 5b.

**Même outillage en local et en CI.** La CI appelle les scripts du dépôt (`scripts/sonar-analyse.sh`, `scripts/trivy-scan.sh`, `scripts/zap-scan.sh`, scripts de démo). Un développeur reproduit donc chaque contrôle sur son poste avant de pousser (DRY, reproductibilité).

## 2. Les outils de build

### Maven (back-troc, back-notif)

Maven compile, teste et empaquette chaque service à partir de son `pom.xml`. Le wrapper `./mvnw` fige la version de Maven : le poste et la CI utilisent la même. Une seule commande, `./mvnw verify`, enchaîne les phases du cycle de vie :

| Phase | Plugin | Rôle |
|---|---|---|
| `compile` | maven-compiler-plugin | Compilation Java 21 |
| `test` | Surefire + agent JaCoCo | Tests unitaires `*Test.java` |
| `package` | spring-boot-maven-plugin | JAR exécutable (`back-troc.jar`) |
| `integration-test` | Failsafe + agent JaCoCo | Tests d'intégration `*IT.java` (Testcontainers) |
| `verify` | Failsafe, JaCoCo | Résultat des tests d'intégration, rapport de couverture, **seuil de 80 %** |

Ensuite, le goal `sonar` (sonar-maven-plugin, version figée dans le `pom.xml`) envoie à SonarQube le code, les résultats de tests et le rapport JaCoCo.

L'image Docker est construite en deux étapes (multi-stage). La première compile avec Maven dans un JDK. La seconde ne garde que le JAR, sur un JRE, avec un utilisateur non-root.

### Front (à venir)

Le front sera un mini front HTML/JS statique servi par nginx (connexion Keycloak PKCE, liste et publication d'annonces). Il n'a ni bundler ni dépendances npm : aucun outil de build n'est nécessaire (KISS). Il est contrôlé par :
- les tests de bout en bout et ZAP, qui passent par nginx ;
- Trivy, sur l'image nginx qui le sert.

## 3. Étapes, outils, indicateurs et seuils bloquants

| Étape | Outil | Indicateur suivi | Seuil bloquant |
|---|---|---|---|
| Détection de secrets | gitleaks 8.30 (`securite.yml`) | Sécurité : secrets dans l'historique Git | ≥ 1 secret |
| Tests unitaires | JUnit 5, Mockito, AssertJ, Spring Test (Surefire) | Fonctionnalité | ≥ 1 test en échec |
| Tests d'intégration | Testcontainers : PostgreSQL et Kafka réels (Failsafe) | Fonctionnalité, fiabilité (contrat Kafka, DLQ, idempotence) | ≥ 1 test en échec |
| Couverture | JaCoCo | Maintenabilité | < 80 % de lignes couvertes |
| Analyse statique | SonarQube Community 26.12, quality gate « Petite Maison » | Maintenabilité (duplication = mesure de DRY, dette), fiabilité (bugs), sécurité (vulnérabilités) | couverture < 80 %, duplication ≥ 3 %, maintenabilité < A, fiabilité < A, ≥ 1 vulnérabilité bloquante ou haute |
| Dépendances | Trivy 0.77 `fs` (pom.xml) | Sécurité : CVE des bibliothèques | ≥ 1 CRITICAL corrigeable |
| Image Docker | Trivy 0.77 `image` | Sécurité : CVE de l'OS et du JRE de l'image | ≥ 1 CRITICAL corrigeable |
| Tests de bout en bout | Scripts `demo-troc.sh`, `demo-notif.sh` (curl à travers nginx, Keycloak, Kafka) | Fonctionnalité (critères d'acceptation US1 à US5) | ≥ 1 critère en échec |
| Scan dynamique | OWASP ZAP 2.17 : baseline + API authentifiée | Sécurité : configuration HTTP, injections, divulgation | ≥ 1 alerte de risque élevé |
| Tests de charge (à venir) | JMeter, sur Minikube | Performance : latence p95, taux d'erreurs, débit | à fixer dans `docs/indicateurs.md` |
| Montée en charge et disponibilité | `deploy-k8s.sh charge` et `disponibilite` (HPA, sondes, mise à jour progressive) | Fiabilité, performance : réplicas, requêtes en échec pendant un redéploiement | voir `docs/deploiement.md` |

Les seuils de la quality gate et leur justification sont dans [`indicateurs.md`](indicateurs.md). Les résultats réels des scans sont dans [`securite/resultats-scans.md`](securite/resultats-scans.md).

Images d'outils figées par version **et** par empreinte SHA-256 (gitleaks, Trivy, ZAP). Une image modifiée après coup sur le registre ne sera pas exécutée : c'est une protection de la chaîne d'approvisionnement.

## 4. Processus de test

| Type de test | Outil | Moment | Sorties attendues | Partie prenante |
|---|---|---|---|---|
| Unitaire | JUnit 5, Mockito, AssertJ, Spring Security Test | Poste (`./mvnw verify`), chaque push | 0 échec ; rapports Surefire (XML) en artifact | Développeurs |
| Intégration | Testcontainers (PostgreSQL 17, Kafka 4.1), Failsafe | Poste, chaque push | 0 échec ; contrat JSON Kafka vérifié entre back-troc et back-notif ; rapports Failsafe | Développeurs, Lead Developer |
| Couverture | JaCoCo | Poste, chaque push | ≥ 80 % ; rapport HTML en artifact | Lead Developer |
| Analyse statique | SonarQube (quality gate) | Poste (`sonar-analyse.sh`), chaque push | Quality gate « Passed » ; tableau de bord (dette, duplication, notes A à E) | Lead Developer, QA |
| Secrets | gitleaks | Chaque push | 0 secret ; rapport SARIF | RSSI |
| Composition logicielle (SCA) | Trivy fs et image | Chaque push | 0 CRITICAL corrigeable ; rapports txt, JSON, SARIF | RSSI, Ops |
| Bout en bout (acceptation) | Scripts de démo (curl) | Pull request vers `main` | Tous les critères d'acceptation US1 à US5 « OK » | Product Owner, QA |
| Sécurité dynamique (DAST) | OWASP ZAP | Pull request vers `main` | 0 alerte de risque élevé ; rapports HTML et JSON | RSSI |
| Performance (à venir) | JMeter | Avant la mise en production, sur Minikube (recette) | Latence p95 et taux d'erreurs sous les seuils ; rapport HTML JMeter | Ops, Product Owner |

### Conformité réglementaire

- **RGPD (minimisation, art. 5.1.c ; protection dès la conception, art. 25).**
  - Des tests unitaires vérifient que l'événement Kafka `troc.annonce-publiee` ne transporte ni description ni pseudo (`PublicateurEvenementsTest`), et que l'API n'expose jamais l'identifiant Keycloak de l'auteur (`AnnonceControllerTest`).
  - Les erreurs ne contiennent aucune trace technique (`$.trace` absent, vérifié par les tests).
  - Les rapports gitleaks masquent les valeurs trouvées (`--redact`).
- **RGAA (accessibilité des services en ligne).** Le front n'existe pas encore. Une fois livré, il sera contrôlé automatiquement en CI (axe-core ou Lighthouse sur les pages principales), avec un contrôle manuel avant la mise en production. Partie prenante : Product Owner.
- **Sécurité (ISO/IEC 27002:2022).** Les mesures visées par chaque contrôle (développement sécurisé, tests de sécurité, gestion des vulnérabilités techniques) sont détaillées dans [`securite/resultats-scans.md`](securite/resultats-scans.md), base du plan de remédiation.

## 5. Captures à faire pour le dossier et la soutenance

1. **Test unitaire qui passe** : sortie de `./mvnw verify` dans le terminal, avec la ligne « Tests run: …, Failures: 0 » et « BUILD SUCCESS » ; ou un test vert dans l'IDE (ex. `PublicateurEvenementsTest`).
2. **Pipeline vert** : onglet Actions de GitHub, une exécution de `back-troc` avec ses deux jobs (`qualite`, `securite`) verts, et `securite` (gitleaks).
3. **Rapport JaCoCo** : `target/site/jacoco/index.html` (couverture par package).
4. **Tableau de bord SonarQube** : page du projet `back-troc` sur http://localhost:9000, avec la quality gate « Passed » et les mesures (couverture, duplication, notes) ; et la page de la quality gate « Petite Maison » avec ses conditions.
5. **Rapport Trivy** : tableau `rapports/trivy/back-troc-image.txt`, ou le log de l'étape « Trivy — image Docker » dans Actions.
6. **Rapport ZAP** : `rapports/zap/api.html` (synthèse des alertes par niveau de risque), artifact `rapports-zap` du workflow `dast`.
7. **Échec volontaire** (optionnel, très parlant à l'oral) : une quality gate en échec, par exemple après avoir baissé la couverture sur une branche de test, pour montrer que la CI bloque.
