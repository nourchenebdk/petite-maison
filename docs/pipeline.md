# Processus CI/CD — La Petite Maison de l'Épouvante

Ce document décrit le chemin d'une modification de code, du poste du développeur jusqu'à la production. Pour chaque étape, il précise l'outil utilisé, l'indicateur suivi et le seuil qui bloque la livraison.

Hébergement : tout est local, sans fournisseur cloud. Le développement tourne sous Docker Compose. La recette et la production tourneront sur Kubernetes local (Minikube), déployé par Argo CD. L'intégration continue tourne sur GitHub Actions.

## 1. Schéma du processus

Les étapes en pointillés et marquées « à venir » seront réalisées à l'étape Minikube + Argo CD.

```mermaid
flowchart LR
    subgraph DEV["Poste du développeur"]
        direction TB
        D1["Code + tests<br/>./mvnw verify"] --> D2["SonarQube local<br/>scripts/sonar-analyse.sh"]
        D2 --> D3["git push<br/>branche feat/*"]
    end

    subgraph CI["Intégration continue : GitHub Actions, à chaque push"]
        direction TB
        S1["securite.yml<br/>gitleaks : secrets<br/>dans tout l'historique"]
        subgraph SM["_service-maven.yml (back-troc, back-notif)"]
            direction TB
            Q1["Build Maven<br/>tests unitaires JUnit 5<br/>tests d'intégration Testcontainers"] --> Q2["JaCoCo<br/>couverture ≥ 80 %"]
            Q2 --> Q3["SonarQube éphémère<br/>quality gate"]
            T1["Trivy fs<br/>dépendances Maven"] --> T2["docker build<br/>image non-root"]
            T2 --> T3["Trivy image<br/>0 CRITICAL corrigeable"]
        end
    end

    subgraph PR["Pull request vers main"]
        direction TB
        P1["dast.yml : stack Compose<br/>tests de bout en bout (US1 à US5)"] --> P2["OWASP ZAP<br/>baseline + API authentifiée"]
        P2 --> P3["Revue de code<br/>+ checks verts"]
    end

    subgraph CD["Livraison et déploiement continus (à venir)"]
        direction TB
        C1["Publication des images<br/>GHCR, tag = SHA du commit"] --> C2["Mise à jour des manifestes<br/>Kubernetes (GitOps)"]
        C2 --> C3["Argo CD<br/>synchronisation"]
        C3 --> C4["Minikube : recette<br/>tests de charge JMeter"]
        C4 --> C5["Minikube : production<br/>validation manuelle"]
    end

    D3 --> S1 & Q1 & T1
    Q3 & T3 & S1 --> P1
    P3 -->|"merge"| C1

    classDef avenir stroke-dasharray: 5 5,fill:#f6f6f6,color:#555
    class C1,C2,C3,C4,C5 avenir
```

**Lecture du schéma.** Un push sur n'importe quelle branche lance trois contrôles indépendants :
- les secrets (gitleaks) ;
- la qualité de chaque service modifié (tests, couverture, SonarQube) ;
- la sécurité de chaque service modifié (Trivy sur les dépendances, puis sur l'image).

Une pull request vers `main` lance en plus la plateforme complète, ses tests de bout en bout et le scan dynamique ZAP. Le merge n'a lieu que si tous les checks sont verts et après revue.

À venir : chaque merge publiera les images, et Argo CD déploiera sur Minikube, d'abord en recette (tests de charge), puis en production après validation.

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

### npm (front React, à venir)

Le front suivra le même principe :
- `npm ci` installe les versions exactes de `package-lock.json` ;
- `npm run lint` et `npm test` assurent la qualité et les tests unitaires ;
- `npm run build` produit le bundle statique servi par nginx ;
- `npm audit` et Trivy contrôlent les dépendances.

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
| Disponibilité (à venir) | Prometheus / Grafana, sondes Kubernetes | Fiabilité : disponibilité, redémarrages | à fixer avec l'étape Minikube |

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
