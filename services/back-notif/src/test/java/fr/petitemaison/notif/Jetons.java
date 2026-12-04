package fr.petitemaison.notif;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.List;
import java.util.Map;

import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

import fr.petitemaison.notif.securite.ConvertisseurRolesKeycloak;

/**
 * Jetons de test au format Keycloak (sub, preferred_username, realm_access.roles), pour les
 * comptes du scénario de démo. Autorités calculées par le VRAI convertisseur de rôles.
 */
public final class Jetons {

    public static final String SUB_NOURCHENE = "3f8a1c52-0000-4000-8000-000000000001";
    public static final String SUB_ALICE = "3f8a1c52-0000-4000-8000-000000000002";
    public static final String SUB_LILIA = "3f8a1c52-0000-4000-8000-000000000003";

    private Jetons() {
    }

    public static JwtRequestPostProcessor nourchene() {
        return jeton(SUB_NOURCHENE, "nourchene", "membre");
    }

    public static JwtRequestPostProcessor alice() {
        return jeton(SUB_ALICE, "alice", "membre");
    }

    public static JwtRequestPostProcessor lilia() {
        return jeton(SUB_LILIA, "lilia", "membre");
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
