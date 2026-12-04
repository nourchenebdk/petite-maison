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
| back-troc, back-notif, front | *à venir* | | |

Les réseaux sont définis dans [`network.yaml`](network.yaml). `backend` et `monitoring` sont **internes** : ils n'ont aucune sortie Internet et nginx ne peut pas les joindre.

## Démarrage

Prérequis : Docker + Docker Compose v2.

```bash
./scripts/init-local.sh          # génère .env (mots de passe aléatoires) + certificat TLS
docker compose up -d             # démarre la stack
./scripts/create-demo-users.sh   # crée les comptes de démo dans Keycloak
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

## Sécurité : règles appliquées

- **Aucun secret dans le code** : tout est dans `.env` (non versionné, généré aléatoirement). Le repo ne contient que `.env.example`.
- **Un seul point d'entrée** : nginx en HTTPS (TLS 1.2/1.3), redirection HTTP → HTTPS, HSTS, CSP, X-Frame-Options.
- **Rate limiting** sur `/api` et `/auth` (anti brute-force).
- **Keycloak** : politique de mot de passe (12 caractères min.), protection brute-force, PKCE pour le front, console d'admin non exposée.
- **Segmentation réseau** et **moindre privilège** : une base et un compte par service.
- **Conteneurs durcis** : `no-new-privileges`, limites mémoire, healthchecks.
