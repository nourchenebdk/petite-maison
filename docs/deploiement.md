# Déploiement sur Kubernetes local (Minikube)

L'environnement de recette est **managé par l'orchestrateur** : Kubernetes redémarre les pods en échec, met à jour les services sans coupure et ajoute des réplicas sous charge. Tout tourne en local, sans fournisseur cloud. Un seul script fait tout : `scripts/deploy-k8s.sh`.

## 1. Règle d'exploitation : Compose et Minikube jamais ensemble

Les deux partagent la même VM Docker (5 Go, `.wslconfig`), et chacun en occupe presque toute la mémoire.

- Avant Minikube : `docker compose --profile qualite stop`. Le script vérifie que la stack Compose est arrêtée et s'arrête sinon.
- Avant Compose : `./scripts/deploy-k8s.sh arreter` (port-forward, puis `minikube stop`).

## 2. Déployer

Prérequis :
- Minikube 1.39 et kubectl 1.37 (winget) ;
- `.env` et le certificat générés par `./scripts/init-local.sh` ;
- l'analyse HTTPS d'Avast désactivée (voir § 6).

```bash
./scripts/deploy-k8s.sh                # tout : cluster, images, Secrets, manifestes, comptes, accès, démos
./scripts/deploy-k8s.sh demos          # rejouer demo-troc.sh et demo-notif.sh dans le cluster
./scripts/deploy-k8s.sh mesures        # kubectl top -> rapports/k8s/kubectl-top.txt
./scripts/deploy-k8s.sh charge         # montée en charge (HPA 1 -> 2) -> rapports/k8s/hpa.txt
./scripts/deploy-k8s.sh disponibilite  # requêtes pendant un redéploiement -> rapports/k8s/disponibilite.txt
./scripts/deploy-k8s.sh arreter
```

Étapes de `deploy-k8s.sh` :

| # | Étape | Comment |
|---|---|---|
| 1 | Cluster | `minikube start --driver=docker --memory=4096 --cpus=3 --addons=metrics-server`, après vérification qu'aucun certificat d'Avast n'intercepte l'API |
| 2 | Images | `minikube image build -f Dockerfile` : les images sont construites dans le cluster et jamais publiées (`imagePullPolicy: Never`) |
| 3 | Secrets | `pme-secrets`, généré depuis `.env` (aucun mot de passe dans Git) ; `pme-tls`, le certificat auto-signé |
| 4 | ConfigMaps | Générés depuis `infra/` : script d'initialisation PostgreSQL, realm Keycloak, `nginx.conf`. Ce sont les **mêmes fichiers que Compose** (DRY) |
| 5 | Manifestes | `kubectl -n pme apply -f deploy/k8s/` |
| 6 | Attente | Sondes de disponibilité de chaque pod, Job de création des topics Kafka |
| 7 | Comptes | `CIBLE=k8s ./scripts/create-demo-users.sh` |
| 8 | Accès | `kubectl port-forward svc/nginx 443:443` vers https://localhost |
| 9 | Démos | `CIBLE=k8s` `demo-troc.sh` et `demo-notif.sh` |

## 3. Ce qui est déployé (`deploy/k8s/`)

| Composant | Objet | Points clés |
|---|---|---|
| Namespace `pme` | Namespace | Pod Security **`restricted`** (enforce + warn) |
| PostgreSQL 17 | StatefulSet + volume 1 Gi | Instance unique, une base par service |
| Kafka 4.1 KRaft | StatefulSet + volume 1 Gi, Service headless, Job `kafka-init` | Un broker ; voir l'expérimentation (b) de [`experimentation/protocole.md`](experimentation/protocole.md) |
| Keycloak 26 | Deployment | Realm importé depuis le ConfigMap, `start-dev` (constat A4) |
| back-troc | Deployment + **HPA** (1 à 2 réplicas, 70 % de CPU) | Mise à jour progressive (`maxUnavailable: 0`), pause `preStop` de 5 s |
| back-notif | Deployment | Idem, sans HPA |
| nginx | Deployment (`nginx-unprivileged`), Service 443 -> 8443 | Même `nginx.conf` que Compose ; seul le fichier d'environnement change (résolveur DNS, adresses des Services) |

Sécurité commune à tous les pods :
- non-root ;
- seccomp `RuntimeDefault` ;
- aucune capacité Linux, aucune élévation de privilèges ;
- système de fichiers en lecture seule, sauf Keycloak `start-dev` (constat A4) ;
- requests et limits CPU et mémoire, sondes `startup`, `readiness` et `liveness`.

L'observabilité (Prometheus, Grafana) reste démontrée dans Compose. Dans le cluster, l'HPA n'utilise que metrics-server.

## 4. Résultats mesurés (2026-12-10)

### Mémoire : estimation et mesure (`kubectl top`, au repos)

| Composant | Request / limit | Estimation | **Mesure** | Écart |
|---|---|---|---|---|
| Keycloak (`-Xmx384m`) | 512 / 768 Mi | ~550 Mi | **592 Mi** | +8 % |
| Kafka (`-Xmx256m`) | 384 / 640 Mi | ~420 Mi | **467 Mi** | +11 % |
| back-troc (`MaxRAMPercentage=55`) | 256 / 384 Mi | ~300 Mi | **291 Mi** | -3 % |
| back-notif | 256 / 384 Mi | ~300 Mi | **285 Mi** | -5 % |
| PostgreSQL | 128 / 256 Mi | ~80 Mi | **105 Mi** | +31 % |
| nginx | — | ~10 Mi | **6 Mi** | — |
| **Namespace `pme`** | | ~1 660 Mi | **1 746 Mi** | **+5 %** |
| Système (`kube-system`, dont metrics-server) | | ~680 Mi | **482 Mi** | -29 % |
| **Nœud Minikube** (pods + kubelet, containerd, cache) | 4 096 Mi alloués | | **3 079 Mi (62 %)** | |

L'estimation tient à 5 % près pour l'application.
- **Keycloak et Kafka** dépassent leur request, mais restent sous leur limite. En production, il faudrait relever leurs requests à la consommation mesurée, pour que l'ordonnanceur réserve la bonne quantité.
- **Les services Spring** utilisent 76 % de leur limite. Un deuxième réplica de back-troc (~290 Mi) tient dans le nœud.

### Montée en charge (`deploy-k8s.sh charge`)

8 boucles de requêtes authentifiées pendant 180 s, depuis un pod du cluster, sur `GET /api/troc/annonces`. Relevé de l'HPA toutes les 15 s :

| Temps | CPU (cible 70 %) | Réplicas |
|---|---|---|
| 0 à 46 s | 40 % (premières mesures de metrics-server en retard) | 1 |
| 62 s | 242 % | 1 |
| **78 s** | 242 % | **2** |
| 124 à 171 s | 304 % (pic) | 2 |
| 294 s | 2 % (charge terminée) | 2 |
| **356 s** | 2 % | **1** (après la fenêtre de stabilisation de 60 s) |

Le nombre de réplicas suit la charge dans les deux sens, sans intervention.

### Disponibilité (`deploy-k8s.sh disponibilite`)

Une requête authentifiée toutes les 0,5 s à travers nginx (https://localhost), avec un délai maximum de 3 s :

| Scénario | Requêtes | Échecs | Fenêtre des échecs |
|---|---|---|---|
| Mise à jour progressive de back-troc (35 s) | 47 | **0** | 0 s |
| Suppression brutale de l'unique pod (recréé et prêt en 27 s) | 34 | 24 (23 × 502, 1 délai dépassé) | 25 s |

- **Mise à jour sans coupure.** Avant la pause `preStop`, 3 requêtes échouaient pendant la bascule : le pod arrêté recevait encore du trafic pendant le retrait asynchrone de ses endpoints. La pause de 5 s avant l'arrêt a supprimé ces échecs.
- **Panne d'un pod.** Kubernetes recrée le pod seul. Avec un seul réplica, le service est interrompu le temps du démarrage, environ 25 s. En production, `minReplicas: 2` supprime cette coupure, pour environ 290 Mi de plus.

## 5. Limites et remédiations

Elles sont décrites avec les mesures ISO/IEC 27002 dans [`securite/resultats-scans.md`](securite/resultats-scans.md) :

- **A4** : Keycloak en `start-dev` ;
- **A5** : Kafka en `PLAINTEXT` ;
- **A6** : aucune NetworkPolicy. Minikube tourne sans Calico, donc le cloisonnement de `network.yaml` n'a pas d'équivalent dans le cluster.

Cible production : étapes 5a et 5b de [`pipeline.md`](pipeline.md), c'est-à-dire un registre d'images et un déploiement automatisé.

## 6. Dépannage

| Symptôme | Cause | Action |
|---|---|---|
| kubectl : « x509: certificate signed by unknown authority », ou nœud « NotReady » | Analyse HTTPS d'Avast, y compris sur 127.0.0.1 et `registry.k8s.io` | Arrêter l'Agent Web d'Avast. Vérifier que le certificat de https://github.com est émis par Sectigo, pas par Avast. Puis `minikube delete` et relancer |
| Le script refuse de démarrer : stack Compose active | Règle du § 1 | `docker compose --profile qualite stop` |
| Image introuvable (`ErrImageNeverPull`) | Construction échouée | Relancer sans `SANS_BUILD=1` ; le script vérifie l'image avec `minikube image ls` |
| Objets dans `default` | `kubectl apply` sans namespace | Toujours `kubectl -n pme apply -f deploy/k8s/` |

## 7. Captures pour le dossier et la soutenance

1. `kubectl -n pme get pods -o wide` : tous les pods `Running` et `1/1`.
2. Fin de `./scripts/deploy-k8s.sh` : « stack prête en … s », puis « demo-troc.sh : 14 critères OK » et « demo-notif.sh : 16 critères OK ».
3. `kubectl get ns pme --show-labels` : le label `pod-security.kubernetes.io/enforce=restricted`.
4. `rapports/k8s/kubectl-top.txt` : la consommation réelle, à comparer au tableau du § 4.
5. `rapports/k8s/hpa.txt`, ou `kubectl -n pme get hpa -w` pendant `charge` : le passage de 1 à 2 réplicas, puis le retour à 1.
6. `rapports/k8s/disponibilite.txt` : 0 échec pendant la mise à jour progressive.
7. `kubectl -n pme get secrets` : les Secrets existent, sans que leur contenu soit affiché, et ils viennent de `.env`, pas de Git.
8. Navigateur sur https://localhost/auth/ (Keycloak à travers nginx dans le cluster), avec le cadenas du certificat auto-signé.
