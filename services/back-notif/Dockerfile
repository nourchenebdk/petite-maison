# syntax=docker/dockerfile:1
# =============================================================================
# back-notif : image multi-étapes
#  1. build : compilation + tests unitaires (*Test). Les tests d'intégration (*IT)
#     démarrent des conteneurs (Testcontainers) : ils tournent en CI, pas ici.
#  2. exécution : JRE seul (pas de JDK, pas de Maven, pas de sources), utilisateur non-root.
# =============================================================================
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /src

# Dépendances d'abord : couche mise en cache tant que pom.xml ne change pas
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -B -q dependency:go-offline

COPY src src
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -B package

# -----------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-noble

RUN groupadd --system --gid 10001 notif \
 && useradd --system --uid 10001 --gid notif --no-create-home --shell /usr/sbin/nologin notif

WORKDIR /app
# l'application appartient à root et n'est pas modifiable par l'utilisateur qui l'exécute
COPY --from=build /src/target/back-notif.jar app.jar
USER 10001:10001

# 8080 : API (routée par nginx) ; 8081 : Actuator (réseau interne uniquement)
EXPOSE 8080 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
