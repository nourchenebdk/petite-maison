package fr.petitemaison.notif.securite;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class ConvertisseurRolesKeycloakTest {

    private final ConvertisseurRolesKeycloak convertisseur = new ConvertisseurRolesKeycloak();

    private static Jwt.Builder jeton() {
        return Jwt.withTokenValue("jeton").header("alg", "RS256").subject("sub-1");
    }

    @Test
    void les_roles_du_realm_deviennent_des_roles_spring() {
        Jwt jwt = jeton().claim("realm_access", Map.of("roles", List.of("membre", "moderateur"))).build();

        assertThat(convertisseur.convert(jwt))
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_membre", "ROLE_moderateur");
    }

    @Test
    void sans_claim_realm_access_aucune_autorite() {
        assertThat(convertisseur.convert(jeton().claim("scope", "openid").build())).isEmpty();
    }

    @Test
    void claim_roles_mal_forme_aucune_autorite() {
        assertThat(convertisseur.convert(jeton().claim("realm_access", Map.of("roles", "membre")).build())).isEmpty();
    }

    @Test
    void le_principal_est_le_pseudo_et_jamais_l_identifiant_keycloak() {
        Jwt jwt = jeton().claim("preferred_username", "alice")
                .claim("realm_access", Map.of("roles", List.of("membre"))).build();

        var authentification = SecuriteConfig.convertisseurAuthentification().convert(jwt);

        assertThat(authentification.getName()).isEqualTo("alice");
        assertThat(authentification.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_membre");
    }
}
