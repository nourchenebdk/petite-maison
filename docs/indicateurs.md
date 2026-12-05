# Indicateurs de qualité — définitions, seuils et mesures

Ce document fixe les **indicateurs de qualité** du POC (§ 1.1.2 et § 1.2.3 des consignes). Pour chacun, il donne :
- l'outil qui le mesure dans la CI ([`pipeline.md`](pipeline.md)) ;
- le seuil qui bloque la livraison ;
- la valeur mesurée ;
- l'analyse qui en découle pour réduire la dette technique.

Les valeurs sont celles réellement obtenues le 5 décembre 2026, sur la branche `feat/pipeline-securite`. Le détail des constats de sécurité est dans [`securite/resultats-scans.md`](securite/resultats-scans.md).

## 1. Seuils de la quality gate SonarQube « Petite Maison »

La quality gate porte sur **tout le code**, pas seulement sur le code nouveau. Elle est créée par `scripts/sonar-analyse.sh` (même script en local et en CI) et désignée comme gate par défaut. SonarQube 26 utilise le mode MQR, où les notes vont de A (1) à E (5).

| Indicateur | Métrique SonarQube | Condition d'échec | Seuil retenu |
|---|---|---|---|
| Couverture de tests | `coverage` | < 80 | **≥ 80 %** |
| Duplication (mesure de DRY) | `duplicated_lines_density` | > 2,9 | **< 3 %** (mesure au dixième : 3,0 % échoue) |
| Maintenabilité | `software_quality_maintainability_rating` | > A | **A**, c'est-à-dire un ratio de dette ≤ 5 % (grille SonarQube par défaut : A ≤ 5 %, B ≤ 10 %, C ≤ 20 %, D ≤ 50 %) |
| Fiabilité | `software_quality_reliability_rating` | > A | **A** : aucun bug, quelle que soit sa gravité |
| Sécurité | `software_quality_security_rating` | > C | **0 vulnérabilité bloquante ou critique** : D = au moins une haute, E = au moins une bloquante. La gravité « haute » du mode MQR correspond à « critique » de l'ancien mode |

Le seuil de couverture est aussi vérifié par JaCoCo pendant `./mvnw verify` (`jacoco.couverture.minimale` = 0,80 dans chaque `pom.xml`). Une baisse de couverture bloque donc dès le poste du développeur, avant même SonarQube.

## 2. Valeurs mesurées

| Famille | Indicateur | Outil | Seuil | back-troc | back-notif | Statut |
|---|---|---|---|---|---|---|
| **Fonctionnalité** | Tests unitaires en échec | JUnit 5 (Surefire) | 0 | 0 / 60 | 0 / 61 | ✅ |
| | Tests d'intégration en échec (PostgreSQL et Kafka réels) | Testcontainers (Failsafe) | 0 | 0 / 2 | 0 / 2 | ✅ |
| | Critères d'acceptation US1 à US5 de bout en bout | `demo-troc.sh`, `demo-notif.sh` (CI `dast.yml`) | 0 échec | 14 / 14 critères OK (local) | 16 / 16 critères OK (local) | ✅ |
| **Maintenabilité** | Couverture | JaCoCo → SonarQube | ≥ 80 % | 100,0 % | 99,6 % | ✅ |
| | Duplication | SonarQube | < 3 % | 0,0 % | 0,0 % | ✅ |
| | Ratio de dette (note) | SonarQube | ≤ 5 % (A) | 0,0 % (A) | 0,0 % (A) | ✅ |
| | Dette technique estimée | SonarQube | — | 0 min | 0 min | — |
| | Taille | SonarQube (ncloc) | — | 851 lignes | 907 lignes | — |
| **Fiabilité** | Note de fiabilité (bugs) | SonarQube | A | A | A | ✅ |
| | Messages en erreur isolés sans bloquer le flux (DLQ, idempotence) | Tests d'intégration back-notif | 0 échec | — | vérifié | ✅ |
| | Disponibilité, redémarrages | Prometheus, sondes Kubernetes | à fixer | à venir (Minikube) | à venir | ⏳ |
| **Sécurité** | Secrets dans l'historique | gitleaks | 0 | 0 (dépôt entier) | | ✅ |
| | Vulnérabilités du code (note) | SonarQube | ≤ C | A (D avant la décision S1) | A (D avant la décision S1) | ✅ S1 accepté |
| | CVE CRITICAL corrigeables actives (dépendances) | Trivy fs | 0 | 0 (17 avant correction ; 2 acceptées jusqu'au 31/01/2027) | 0 (idem) | ✅ T1 accepté |
| | CVE CRITICAL corrigeables actives (image) | Trivy image | 0 | 0 (OS : 0 HIGH/CRITICAL) | 0 (OS : 0 HIGH/CRITICAL) | ✅ |
| | Alertes DAST de risque élevé | OWASP ZAP (baseline + API authentifié) | 0 | 0 élevé ; API : 0 moyen, 0 faible (4 faibles au 1er scan, corrigées). Baseline : 5 moyennes et 4 faibles, toutes propres à Keycloak | | ✅ |
| **Performance** | Latence p95, taux d'erreurs, débit | JMeter (à venir) | proposés ci-dessous | à venir | à venir | ⏳ |

Seuils de performance **proposés** (à valider avec le Product Owner, puis à mesurer sur Minikube) :
- latence p95 < 300 ms pour la liste des annonces et des notifications, avec 50 utilisateurs simultanés ;
- taux d'erreurs < 1 % ;
- délai publication → notification (Kafka) < 2 s au p95.

## 3. Analyse : ce que révèlent les mesures et axes de réduction de la dette

**Constat principal : la dette du code est faible, la dette des dépendances ne l'est pas.** SonarQube mesure une dette de 0 minute, 0 % de duplication et une couverture proche de 100 %. Ces chiffres décrivent le code écrit par l'équipe, qui est petit (environ 900 lignes par service) et entièrement testé. En revanche, Trivy a trouvé 17 vulnérabilités par service dans les bibliothèques. La dette la plus coûteuse du POC est donc ailleurs : **le socle technique arrive en fin de support**. La note de dette SonarQube ne la voit pas.

Axes de réduction, par priorité :

1. **Dette de plateforme : migrer vers Spring Boot 4 (Spring Framework 7).**
   - Spring Boot 3.5 n'est plus maintenu en open source. Les correctifs doivent déjà être forcés à la main (Tomcat, Jackson, pilote PostgreSQL, bibliothèques de Kafka).
   - Deux CVE CRITICAL de `spring-webmvc` (T1) n'ont de correctif qu'en version 7 : risque accepté jusqu'au 31 janvier 2027, migration estimée à environ 5 jours (remédiation R1 de [`securite/resultats-scans.md`](securite/resultats-scans.md)).
   - Chaque version forcée est une dette en soi : elle doit être suivie et retirée après la migration.
   - Action : planifier la migration (une branche par service, la CI comme filet de sécurité). Ensuite, retirer les propriétés `tomcat.version`, `jackson-bom.version`, `postgresql.version` et le `dependencyManagement` ajoutés.
2. **Automatiser la veille des dépendances.**
   - Les versions sont aujourd'hui mises à jour à la main et à plusieurs endroits : images des outils dans les workflows, version de SonarQube dans `docker-compose.yml` et dans `_service-maven.yml`, correctifs dans deux `pom.xml`.
   - Action : Dependabot ou Renovate (Maven, Docker, GitHub Actions). Une pull request par mise à jour, validée par la même CI.
3. **Tenir les acceptations de risque à jour plutôt que les laisser s'accumuler.**
   - S1 (CSRF) est accepté de façon permanente sous condition (pas de cookie). T1 (spring-webmvc) est accepté jusqu'au 31 janvier 2027 : `.trivyignore` expire et la CI redevient rouge si la migration vers Spring Boot 4 n'est pas faite.
   - Une exception sans échéance est une dette invisible. Une gate durablement rouge finit par être ignorée, ce qui est pire encore. Chaque exception a donc un propriétaire, une justification et une date.
4. **Duplication entre services, voulue mais à surveiller.**
   - La sécurité JWT et le gestionnaire d'erreurs sont dupliqués entre back-troc et back-notif, par décision d'architecture : services indépendants, sans bibliothèque commune.
   - SonarQube mesure la duplication par projet. Il affiche donc 0 % et ne voit pas cette copie.
   - Risque : les deux copies divergent, par exemple si un correctif n'est appliqué qu'à un seul service.
   - Action : un test d'intégration identique dans chaque service, sur le même comportement attendu (401, 403, format ProblemDetail). Revoir la décision si un troisième service arrive.
5. **Contrat d'API écrit à la main.**
   - `docs/api/openapi.yaml` sert au scan ZAP et à la documentation, mais rien ne garantit qu'il reste fidèle aux contrôleurs.
   - Action : valider en test d'intégration les réponses réelles contre ce contrat (par exemple avec un validateur OpenAPI).
6. **Qualité des tests au-delà de la couverture.**
   - Une couverture de 100 % dit que chaque ligne est exécutée, pas que les tests détectent une régression.
   - Action, optionnelle : des tests de mutation (PIT) sur les classes métier, pour mesurer la capacité des tests à détecter un défaut.
7. **Indicateur performance à rendre mesurable.**
   - Aucun test de charge n'existe encore.
   - Action : un plan JMeter dans la CI de recette (Minikube), avec les seuils proposés au § 2.
