package fr.petitemaison.troc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.List;
import java.util.Map;

import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

import fr.petitemaison.troc.securite.ConvertisseurRolesKeycloak;

/**
 * Jetons de test au format Keycloak (sub, preferred_username, realm_access.roles).
 * Les autorités sont calculées par le VRAI convertisseur de rôles de l'application.
 */
public final class Jetons {

    public static final String SUB_NOURCHENE = "3f8a1c52-0000-4000-8000-000000000001";

    private Jetons() {
    }

    public static JwtRequestPostProcessor nourchene() {
        return jeton(SUB_NOURCHENE, "nourchene", "membre");
    }

    public static JwtRequestPostProcessor alice() {
        return jeton("3f8a1c52-0000-4000-8000-000000000002", "alice", "membre");
    }

    public static JwtRequestPostProcessor emilie() {
        return jeton("3f8a1c52-0000-4000-8000-000000000004", "emilie", "moderateur", "membre");
    }

    public static JwtRequestPostProcessor sansRole() {
        return jeton("3f8a1c52-0000-4000-8000-000000000009", "inconnu");
    }

    private static JwtRequestPostProcessor jeton(String sub, String pseudo, String... roles) {
        return jwt()
                .jwt(j -> j.subject(sub)
                        .claim("preferred_username", pseudo)
                        .claim("realm_access", Map.of("roles", List.of(roles))))
                .authorities(new ConvertisseurRolesKeycloak());
    }
}
