package fr.petitemaison.troc.securite;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Traduit les rôles du realm Keycloak (claim realm_access.roles) en autorités Spring :
 * "membre" devient ROLE_membre, "moderateur" devient ROLE_moderateur.
 * Un jeton sans rôle n'obtient aucune autorité (refus par défaut).
 */
public class ConvertisseurRolesKeycloak implements Converter<Jwt, Collection<GrantedAuthority>> {

    static final String CLAIM_REALM_ACCESS = "realm_access";

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        Map<String, Object> realmAccess = jwt.getClaimAsMap(CLAIM_REALM_ACCESS);
        if (realmAccess == null || !(realmAccess.get("roles") instanceof Collection<?> roles)) {
            return List.of();
        }
        return roles.stream()
                .map(String::valueOf)
                .<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
    }
}
