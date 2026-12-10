# Protocole d'expérimentation

Deux expérimentations, toutes deux citées en exemple dans les consignes, valident des choix d'architecture du POC :

- **(a)** la plateforme CI/CD, avec ses outils qualité et ses tests : SonarQube, JaCoCo, Trivy, OWASP ZAP ;
- **(b)** le déploiement de Kafka dans Kubernetes (Minikube), avec un test de publication et de consommation par `demo-notif.sh`.

Chaque expérimentation donne :

- l'environnement exact ;
- les étapes pour la reproduire ;
- les résultats mesurés ;
- les difficultés rencontrées ;
- les limites ;
- la décision d'adoption ou de rejet, avec sa justification.

## Environnement commun

| Élément | Valeur |
|---|---|
| Poste | Windows 11 Home, 7,9 Go de RAM, Git Bash |
| Docker | Docker Desktop, VM WSL2 limitée par `.wslconfig` à 5 Go et 4 processeurs (Docker voit 4,8 Gio) |
| Antivirus | Avast, avec analyse HTTPS : voir « Difficultés » |
| JDK | Temurin 21.0.13 ; Maven par le wrapper `./mvnw` |
| Dépôt | `feat/pipeline-securite` (a), `feat/minikube-argocd` (b) |
| CI | GitHub Actions, runners `ubuntu-latest` |

---

## (a) Plateforme CI/CD : outils qualité et tests

### Question posée

Une chaîne d'outils libres et auto-hébergés (aucun service cloud) peut-elle bloquer automatiquement une livraison qui dégrade la qualité ou la sécurité ? Et avec les mêmes scripts sur le poste et en CI ?

### Technologies et interactions

```mermaid
flowchart LR
  dev[Poste ou push GitHub] --> mvn["Maven verify<br/>JUnit 5 + Testcontainers"]
  mvn --> jacoco["JaCoCo<br/>couverture ≥ 80 %"]
  jacoco --> sonar["SonarQube Community<br/>quality gate « Petite Maison »"]
  dev --> gitleaks["gitleaks<br/>secrets, tout l'historique"]
  dev --> trivyfs["Trivy fs<br/>dépendances Maven"]
  trivyfs --> build[docker build]
  build --> trivyimg["Trivy image<br/>OS + JAR"]
  dev --> compose["Stack Compose<br/>+ démos de bout en bout"]
  compose --> zap["OWASP ZAP<br/>baseline + API authentifiée"]
  sonar & trivyimg & zap & gitleaks --> verdict{"Seuils<br/>bloquants"}
```

| Outil (version) | Rôle | Seuil bloquant |
|---|---|---|
| JUnit 5, Testcontainers (PostgreSQL et Kafka réels) | Tests unitaires et d'intégration | 0 échec |
| JaCoCo | Couverture, vérifiée dès `./mvnw verify` | ≥ 80 % |
| SonarQube Community 26.12, en conteneur | Analyse statique, quality gate sur tout le code | Couverture ≥ 80 %, duplication < 3 %, maintenabilité A, fiabilité A, aucune vulnérabilité bloquante ou critique |
| gitleaks 8.30.1 | Secrets dans l'historique Git | 0 |
| Trivy 0.77.0 | CVE des dépendances (`fs`) et de l'image (`image`) | 0 CRITICAL corrigeable, hors risque accepté et tracé |
| OWASP ZAP 2.17.1 | Scan dynamique (DAST) à travers nginx en HTTPS | 0 alerte de risque élevé |

Toutes les images d'outils sont figées par empreinte SHA-256.

### Étapes pour reproduire

Sur le poste, stack Compose arrêtée pour SonarQube :

```bash
./scripts/init-local.sh                          # .env (secrets aléatoires) + certificat TLS
cd services/back-troc && ./mvnw verify && cd -   # tests + JaCoCo (Docker requis)
./scripts/sonar-analyse.sh                       # SonarQube local + quality gate des deux services
./scripts/trivy-scan.sh fs back-troc             # puis : image back-troc, et idem pour back-notif
docker compose up -d --build && ./scripts/create-demo-users.sh
./scripts/demo-troc.sh && ./scripts/demo-notif.sh   # tests de bout en bout
./scripts/zap-scan.sh                            # DAST ; rapports dans rapports/
```

En CI, les mêmes scripts tournent :

- `back-troc.yml` et `back-notif.yml`, à chaque push : tests, couverture, SonarQube éphémère, Trivy ;
- `securite.yml`, à chaque push : gitleaks ;
- `dast.yml`, sur pull request vers `main` : stack, démos, ZAP.

### Résultats mesurés

| Mesure | Résultat |
|---|---|
| Tests unitaires | back-troc 60, back-notif 61 : 0 échec |
| Tests d'intégration | 2 + 2 : 0 échec |
| Tests de bout en bout | `demo-troc.sh` 14/14, `demo-notif.sh` 16/16 critères |
| Couverture (JaCoCo → SonarQube) | 100,0 % et 99,6 % |
| Quality gate | 1re analyse : **en échec** (constat `java:S4502`, CSRF désactivé, 2 par service). Après décision tracée (S1) : verte, toutes les notes à A |
| Trivy `fs` | 17 vulnérabilités par service (7 CRITICAL) → **15 corrigées** par montée de version, 2 acceptées jusqu'au 31/01/2027 (T1), 0 active |
| Trivy `image` | OS : 0 HIGH/CRITICAL ; JAR : 0 active |
| ZAP, API | 4 alertes faibles → **0** après correction de nginx (les « erreurs 500 » étaient des 502 de nginx hors API) |
| ZAP, baseline | 7 alertes faibles → 4. Les 5 moyennes et 4 faibles restantes viennent de Keycloak |
| gitleaks | 0 secret dans tout l'historique |
| Durée en CI (jobs en parallèle) | Tests + Sonar : 109 à 147 s ; Trivy fs + image : ~235 s ; gitleaks : 8 s ; DAST complet : 496 s |

Le détail des constats est dans [`../securite/resultats-scans.md`](../securite/resultats-scans.md), et les indicateurs dans [`../indicateurs.md`](../indicateurs.md).

### Difficultés rencontrées

1. **Interception TLS par l'antivirus Avast.** L'« analyse HTTPS » remplace tous les certificats par le sien (« Avast Web/Mail Shield Root »).
   - Maven et Java échouent : contournés par `MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT`.
   - Les conteneurs (`docker build`, Trivy, `apk`) échouent, car ils ignorent ce certificat : aucun contournement propre, l'analyse doit être désactivée.
   - L'analyse peut se réactiver après un redémarrage du PC.
   - La CI n'est pas concernée, d'où l'intérêt d'exécuter les mêmes scripts dans les deux environnements.
2. **Limitation de débit de Maven Central (HTTP 429).** Trivy téléchargeait les POM des dépendances et a été bloqué 30 minutes.
   - Correctif : Trivy `fs` en `--offline-scan` sur le dépôt local `~/.m2`, rempli juste avant par `dependency:go-offline`.
   - Le résultat a été vérifié identique au mode en ligne.
3. **Faux départ de la CI.**
   - Les workflows ne se déclenchaient que sur `main` : un déclencheur `push` sur toutes les branches a été ajouté.
   - Des scripts n'avaient pas le droit d'exécution dans Git (Windows ne l'enregistre pas) : corrigé par `git update-index --chmod=+x`.
4. **Ressources.** SonarQube embarque trois JVM. Sur 7,9 Go de RAM, il ne tourne que stack arrêtée ; en CI, c'est un conteneur éphémère.
5. **Lecture des résultats ZAP.** Les « 13 erreurs 500 » venaient de nginx, qui renvoyait des 502 vers le front absent, et non des services. Il a fallu lire le rapport adresse par adresse avant de corriger.

### Limites

- **ZAP** ne couvre que les routes décrites dans `docs/api/openapi.yaml`, écrit à la main ; la baseline ne voit que les pages de Keycloak, tant que le front n'existe pas.
- **SonarQube** mesure la duplication par projet : la copie volontaire de la sécurité entre les deux services lui échappe.
- **Les tests de performance** (JMeter) ne font pas encore partie de la chaîne.
- **Deux acceptations de risque** (S1, T1) sont nécessaires pour que la chaîne soit verte. Elles sont datées et justifiées ; T1 expire, et la CI redeviendra rouge sans migration vers Spring Boot 4.

### Décision : adoption

La chaîne est **adoptée** comme pipeline de référence.

- **Elle a bloqué de vrais problèmes** :
  - 15 CVE corrigées ;
  - un constat de sécurité tranché par une décision tracée ;
  - des en-têtes HTTP corrigés et des réponses HTML ou 502 supprimées.

  Elle prouve donc son utilité au-delà de la démonstration.
- **Coût maîtrisé** : un retour en moins de 4 minutes par service en CI, sans service cloud ni licence, et le code ne sort pas de l'infrastructure.
- **Reproductible** : les mêmes scripts sur le poste et en CI ; les rapports sont conservés en artifacts.

---

## (b) Kafka dans Minikube : publication et consommation

### Question posée

Kafka, base de la communication entre les services, peut-il tourner dans un Kubernetes local sur un poste à 7,9 Go de RAM, à côté du reste de la stack ? Les échanges entre back-troc et back-notif y fonctionnent-ils comme dans Compose ? Et les messages survivent-ils au redémarrage du broker ?

_Section complétée avec les mesures du déploiement : voir plus bas._
