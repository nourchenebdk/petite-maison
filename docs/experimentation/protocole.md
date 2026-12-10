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
- **Coût maîtrisé** : un retour en moins de 4 minutes par service en CI, sans service cloud ni licence : outils auto-hébergés.
- **Reproductible** : les mêmes scripts sur le poste et en CI ; les rapports sont conservés en artifacts.

---

## (b) Kafka dans Minikube : publication et consommation

### Question posée

Kafka, base de la communication entre les services, peut-il tourner dans un Kubernetes local sur un poste à 7,9 Go de RAM, à côté du reste de la stack ? Les échanges entre back-troc et back-notif y fonctionnent-ils comme dans Compose ? Et les messages survivent-ils au redémarrage du broker ?

Mesures du 2026-12-10, sur la branche `feat/minikube-argocd`.

### Environnement de test

| Élément | Valeur |
|---|---|
| Kubernetes | Minikube 1.39.0, driver docker, runtime containerd, Kubernetes v1.37.0, un seul nœud |
| Ressources du nœud | `--memory=4096 --cpus=3`, addon metrics-server ; pas de Calico |
| kubectl | 1.37.3 (winget) ; celui de Docker Desktop (1.32) est trop ancien pour le cluster |
| Kafka | `apache/kafka:4.1.0`, **un broker KRaft** (broker et contrôleur dans le même processus), StatefulSet, volume persistant de 1 Gi, heap de 256 Mo |
| Topics | `troc.annonce-publiee` (3 partitions) et `.dlq`, créés par le Job `kafka-init` (`--if-not-exists`) ; création automatique désactivée |
| Clients | back-troc (producteur, envoi après commit) et back-notif (groupe `back-notif`, réessais puis DLQ), adresse `kafka:9092` |
| Sécurité du cluster | namespace `pme` en Pod Security `restricted` : non-root, système de fichiers en lecture seule, aucune capacité Linux |
| Compose | **arrêté** : Compose et Minikube partagent la même VM Docker de 5 Go |

### Technologies et interactions

```mermaid
flowchart LR
    U["demo-notif.sh<br/>(curl, poste)"] -->|"HTTPS 443<br/>port-forward"| N["nginx"]
    N -->|"/api/troc"| T["back-troc"]
    N -->|"/api/notifications"| B["back-notif"]
    T -->|"INSERT annonce"| P[("PostgreSQL<br/>StatefulSet")]
    T -->|"après commit :<br/>troc.annonce-publiee<br/>clé = catégorie"| K[("Kafka KRaft<br/>kafka-0, volume 1 Gi")]
    K -->|"groupe back-notif"| B
    B -->|"notifications<br/>UNIQUE (membre, annonce)"| P
    B -.->|"3 échecs ou illisible"| D["troc.annonce-publiee.dlq"]
```

Le Service `kafka` est *headless* : chaque client se connecte d'abord à `kafka:9092`, puis à l'adresse annoncée par le broker, `kafka-0.kafka:9092`. C'est le nom DNS stable du pod, qui reste le même après un redémarrage.

### Étapes pour reproduire

```bash
docker compose --profile qualite stop        # Compose et Minikube jamais ensemble
./scripts/deploy-k8s.sh                      # cluster, images, Secrets (.env), manifestes, comptes, démos
./scripts/deploy-k8s.sh demos                # rejouer demo-troc.sh et demo-notif.sh (CIBLE=k8s)
./scripts/deploy-k8s.sh mesures              # kubectl top -> rapports/k8s/kubectl-top.txt

# persistance : redémarrage du broker
kubectl -n pme exec kafka-0 -- /opt/kafka/bin/kafka-get-offsets.sh \
  --bootstrap-server localhost:9092 --topic troc.annonce-publiee     # nombre de messages
kubectl -n pme delete pod kafka-0
kubectl -n pme wait --for=condition=Ready pod/kafka-0 --timeout=300s
# relancer kafka-get-offsets.sh (même nombre), puis :
kubectl -n pme exec kafka-0 -- /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --describe --group back-notif   # LAG = 0
./scripts/deploy-k8s.sh demos                # la chaîne fonctionne après le redémarrage
```

Sous Git Bash, préfixer les commandes `kubectl exec` par `MSYS_NO_PATHCONV=1`.

### Résultats mesurés

| Mesure | Résultat |
|---|---|
| Démarrage de la stack, cluster neuf (de `kubectl apply` à tous les pods prêts) | **284 s**, topics créés |
| `demo-troc.sh` à travers Minikube | **14/14** critères, dont la lecture de l'événement dans Kafka (clé `FIGURINE`, sans description) |
| `demo-notif.sh` à travers Minikube | **16/16** critères : alice notifiée, lilia (BD) et l'auteur non notifiés, isolement entre membres (404) |
| Mémoire de `kafka-0` au repos | **467 Mi** (estimation : ~420 Mi ; limite : 640 Mi) |
| CPU de `kafka-0` au repos | 173m |
| Redémarrage du broker (`delete pod`) | de nouveau prêt en **15 s** |
| Messages avant / après le redémarrage | **3 / 3** : aucune perte, le volume persistant est conservé |
| Groupe `back-notif` après le redémarrage | offset 3/3, **lag 0** ; après les démos suivantes : 5/5, lag 0 |
| Démos rejouées après le redémarrage | **14/14 et 16/16**, aucun redémarrage de conteneur dans le namespace |

Tous les événements de la démo ont la clé `FIGURINE` et tombent donc dans la même partition (2). C'est voulu : l'ordre des annonces est garanti par catégorie.

### Difficultés rencontrées

1. **Interception TLS par Avast, aggravée dans Kubernetes.**
   - Avast intercepte aussi `127.0.0.1`, de façon intermittente (une connexion sur cinq mesurée). L'API de Minikube présente alors un certificat inconnu, et kubectl échoue au hasard (« x509: certificate signed by unknown authority »).
   - Avast intercepte aussi les téléchargements du nœud : Minikube ne peut pas récupérer ses images sur `registry.k8s.io`, et le nœud reste « NotReady ».
   - Correctifs : `scripts/lib/k8s-commun.sh` teste cinq fois l'émetteur du certificat de l'API et s'arrête avec un message clair. Il faut arrêter l'Agent Web d'Avast le temps du déploiement. Vérification : le certificat de `https://github.com` doit être émis par Sectigo, pas par Avast.
2. **`minikube image build` sous Windows.** Sans `-f Dockerfile`, la commande envoie un Dockerfile vide, échoue, et **renvoie quand même 0**. Le script passe `-f` explicitement et vérifie la présence de l'image avec `minikube image ls`.
3. **Namespace perdu.** En retirant Kustomize, les manifestes ont perdu le `namespace` qu'il ajoutait, et tout a été créé dans `default`. Le script applique désormais avec `kubectl -n pme`.
4. **Démo liée à Compose.** `demo-troc.sh` lisait le topic avec `docker compose exec kafka`. Elle passe maintenant par `kubectl exec kafka-0` quand `CIBLE=k8s`, réglé par `deploy-k8s.sh`.
5. **Données de Kafka hors du volume, dans Compose.** En comparant les deux déploiements, on a vu que l'image `apache/kafka` écrit par défaut dans `/tmp` : le volume `kafka-data` de Compose restait vide. Corrigé par `KAFKA_LOG_DIRS=/var/lib/kafka/data` dans les deux environnements.
6. **Pod Security `restricted`.** L'image Kafka écrit sa configuration au démarrage. Avec un système de fichiers en lecture seule, il faut des volumes `emptyDir` pour `/opt/kafka/config`, `/opt/kafka/logs` et `/tmp`.
7. **Mémoire.** Le poste n'a que 7,9 Go de RAM. Il a fallu figer la heap de Kafka (256 Mo) et celle de Keycloak (384 Mo), et limiter les JVM Spring (`MaxRAMPercentage=55`, limite de 384 Mi), pour tout faire tenir dans un nœud de 4 Go.

### Limites

- **Un seul broker, facteur de réplication 1.** Un redémarrage du broker interrompt la publication pendant environ 15 s. Les messages déjà écrits sont conservés, mais une panne du disque les perdrait. En production : 3 brokers, `replication.factor=3`, `min.insync.replicas=2`.
- **Pas de chiffrement ni d'authentification** (`PLAINTEXT`, constat A5 de [`resultats-scans.md`](../securite/resultats-scans.md)), et **pas de NetworkPolicy** (constat A6) : tout pod du namespace peut lire et écrire les topics.
- **Un seul nœud.** Le cluster ne démontre ni la répartition des brokers sur plusieurs nœuds ni la tolérance à la perte d'un nœud.
- **Opérateur non comparé.** Strimzi, l'opérateur Kafka de référence, n'a pas été mesuré : le plan simplifié l'a écarté. Sa version 1.3.1 ne gère d'ailleurs que Kafka 4.2.1 et plus, alors que le POC utilise la 4.1.
- **Persistance testée sur un redémarrage de pod seulement**, pas sur la suppression du cluster (`minikube delete` efface les volumes).

### Décision : adoption, avec conditions pour la production

Kafka en **StatefulSet KRaft à un broker** est **adopté pour le POC et la recette**.

- **Il valide la communication interservices dans l'orchestrateur.** Les mêmes démos passent dans Compose et dans Minikube, sans changement du code des services : seule l'adresse `KAFKA_BOOTSTRAP_SERVERS` change.
- **Il est fiable dans ses limites.** Aucun message n'est perdu au redémarrage du broker, l'identité du pod est stable (`kafka-0.kafka`), et le consommateur reprend sans décalage.
- **Il coûte peu** : 467 Mi et un manifeste lisible, sans opérateur ni CRD (KISS), compatible avec Pod Security `restricted`.

Pour la production, la décision est conditionnelle. Il faudra 3 brokers répliqués, TLS et SASL (A5), et des NetworkPolicies (A6). Un opérateur comme Strimzi sera à réévaluer à ce moment-là : il automatise justement les certificats, les utilisateurs et les mises à jour progressives des brokers.
