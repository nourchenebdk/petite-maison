package fr.petitemaison.troc.securite;

import java.util.List;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;

/**
 * Règles d'acceptation d'un jeton, en plus de la signature (vérifiée avec les clés JWKS) :
 * dates de validité, émetteur attendu et audience attendue.
 * Isolé dans une classe pour être testé unitairement.
 */
final class ValidationJeton {

    private ValidationJeton() {
    }

    static OAuth2TokenValidator<Jwt> validateur(String emetteurAttendu, String audienceAttendue) {
        return new DelegatingOAuth2TokenValidator<>(
                // exp / nbf (avec tolérance d'horloge) + iss
                JwtValidators.createDefaultWithIssuer(emetteurAttendu),
                // aud doit contenir l'API : un jeton émis pour un autre client est refusé
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        audiences -> audiences != null && audiences.contains(audienceAttendue)));
    }
}
