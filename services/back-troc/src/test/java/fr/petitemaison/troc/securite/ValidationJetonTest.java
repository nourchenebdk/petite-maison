package fr.petitemaison.troc.securite;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;

/** Règles d'acceptation d'un jeton Keycloak (hors signature) : émetteur, audience, expiration. */
class ValidationJetonTest {

    private static final String EMETTEUR = "https://localhost/auth/realms/petitemaison";
    private static final String AUDIENCE = "pme-api";

    private final OAuth2TokenValidator<Jwt> validateur = ValidationJeton.validateur(EMETTEUR, AUDIENCE);

    private static Jwt.Builder jetonValide() {
        Instant maintenant = Instant.now();
        return Jwt.withTokenValue("jeton").header("alg", "RS256")
                .issuer(EMETTEUR)
                .audience(List.of(AUDIENCE, "account"))
                .subject("sub-1")
                .issuedAt(maintenant.minusSeconds(10))
                .expiresAt(maintenant.plusSeconds(300));
    }

    @Test
    void un_jeton_emis_par_le_realm_pour_l_api_est_accepte() {
        assertThat(validateur.validate(jetonValide().build()).hasErrors()).isFalse();
    }

    @Test
    void un_autre_emetteur_est_refuse() {
        Jwt jwt = jetonValide().issuer("https://pirate.example/auth/realms/petitemaison").build();

        assertThat(validateur.validate(jwt).hasErrors()).isTrue();
    }

    @Test
    void une_autre_audience_est_refusee() {
        Jwt jwt = jetonValide().audience(List.of("account")).build();

        assertThat(validateur.validate(jwt).hasErrors()).isTrue();
    }

    @Test
    void un_jeton_sans_audience_est_refuse() {
        Jwt jwt = jetonValide().claims(claims -> claims.remove("aud")).build();

        assertThat(validateur.validate(jwt).hasErrors()).isTrue();
    }

    @Test
    void un_jeton_expire_est_refuse() {
        Instant ilYaUneHeure = Instant.now().minusSeconds(3600);
        Jwt jwt = jetonValide().issuedAt(ilYaUneHeure.minusSeconds(300)).expiresAt(ilYaUneHeure).build();

        assertThat(validateur.validate(jwt).hasErrors()).isTrue();
    }
}
