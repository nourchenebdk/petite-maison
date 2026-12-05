package fr.petitemaison.notif.securite;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Sécurité de l'API : resource server OAuth2 (jetons JWT émis par Keycloak).
 * Principe du refus par défaut : toute route non listée ici est refusée.
 * Le membre est identifié par le claim "sub" : chacun ne voit que ses centres d'intérêt
 * et ses notifications.
 */
@Configuration
public class SecuriteConfig {

    static final String MEMBRE = "membre";
    static final String CLAIM_PSEUDO = "preferred_username";

    /**
     * Actuator : servi uniquement sur le port de management 8081 (jamais routé par nginx,
     * qui renvoie 404 sur /actuator). Seuls health et prometheus sont exposés.
     * CSRF désactivé : voir {@link #securiteApi} (même justification, réseau interne en plus).
     */
    @SuppressWarnings("java:S4502") // risque accepté, constat S1 de docs/securite/resultats-scans.md
    @Bean
    @Order(1)
    SecurityFilterChain securiteActuator(HttpSecurity http) throws Exception {
        return http
                .securityMatcher("/actuator/**")
                .authorizeHttpRequests(regles -> regles.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }

    /**
     * API : jeton JWT obligatoire, rôles Keycloak.
     * <p>
     * CSRF désactivé (règle Sonar java:S4502 examinée, constat S1 accepté) : l'API est sans état et
     * n'authentifie que par le jeton de l'en-tête {@code Authorization: Bearer}, qu'un navigateur n'ajoute
     * jamais de lui-même à une requête forgée par un autre site. Aucun cookie ni session : pas de vecteur
     * CSRF (recommandation OWASP, CSRF Prevention Cheat Sheet). À réactiver si l'authentification passe
     * un jour par cookie.
     */
    @SuppressWarnings("java:S4502") // risque accepté, constat S1 de docs/securite/resultats-scans.md
    @Bean
    @Order(2)
    SecurityFilterChain securiteApi(HttpSecurity http, ObjectMapper json) throws Exception {
        ReponsesErreurSecurite erreurs = new ReponsesErreurSecurite(json);
        return http
                .authorizeHttpRequests(regles -> regles
                        .requestMatchers(HttpMethod.GET, "/api/notifications/interets").hasRole(MEMBRE)
                        .requestMatchers(HttpMethod.PUT, "/api/notifications/interets").hasRole(MEMBRE)
                        .requestMatchers(HttpMethod.GET, "/api/notifications").hasRole(MEMBRE)
                        .requestMatchers(HttpMethod.PATCH, "/api/notifications/*/lue").hasRole(MEMBRE)
                        .anyRequest().denyAll())
                .oauth2ResourceServer(rs -> rs
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(convertisseurAuthentification()))
                        .authenticationEntryPoint(erreurs)
                        .accessDeniedHandler(erreurs))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(erreurs)
                        .accessDeniedHandler(erreurs))
                // API sans état (jeton Bearer, pas de cookie de session) : CSRF sans objet
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }

    /**
     * Décodeur JWT : signature vérifiée avec les clés publiques du realm (JWKS, réseau interne),
     * puis dates, émetteur et audience (cf. {@link ValidationJeton}).
     */
    @Bean
    JwtDecoder jwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri,
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String emetteur,
            @Value("${spring.security.oauth2.resourceserver.jwt.audiences}") String audience) {
        NimbusJwtDecoder decodeur = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decodeur.setJwtValidator(ValidationJeton.validateur(emetteur, audience));
        return decodeur;
    }

    static JwtAuthenticationConverter convertisseurAuthentification() {
        JwtAuthenticationConverter convertisseur = new JwtAuthenticationConverter();
        convertisseur.setJwtGrantedAuthoritiesConverter(new ConvertisseurRolesKeycloak());
        // nom du principal = pseudo (logs lisibles, jamais l'identifiant Keycloak)
        convertisseur.setPrincipalClaimName(CLAIM_PSEUDO);
        return convertisseur;
    }
}
