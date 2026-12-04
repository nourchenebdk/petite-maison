package fr.petitemaison.troc.securite;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Membre authentifié, extrait du jeton Keycloak.
 *
 * @param id     claim "sub" : identifiant technique, stocké mais jamais exposé
 * @param pseudo claim "preferred_username" : seule identité affichée aux autres membres
 */
public record Auteur(String id, String pseudo) {

    static final String CLAIM_PSEUDO = "preferred_username";

    public static Auteur depuis(Jwt jwt) {
        String pseudo = jwt.getClaimAsString(CLAIM_PSEUDO);
        // pas de repli sur "sub" : l'identifiant Keycloak ne doit jamais devenir public
        return new Auteur(jwt.getSubject(), pseudo != null ? pseudo : "membre");
    }
}
