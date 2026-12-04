package fr.petitemaison.troc.securite;

import java.io.IOException;
import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 401 et 403 au même format ProblemDetail (RFC 9457) que les autres erreurs de l'API.
 * L'en-tête WWW-Authenticate (RFC 6750) est conservé ; le corps reste générique
 * pour ne pas renseigner un attaquant sur la raison exacte du refus.
 */
class ReponsesErreurSecurite implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final BearerTokenAuthenticationEntryPoint enTeteBearer = new BearerTokenAuthenticationEntryPoint();
    private final BearerTokenAccessDeniedHandler refusBearer = new BearerTokenAccessDeniedHandler();
    private final ObjectMapper json;

    ReponsesErreurSecurite(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public void commence(HttpServletRequest requete, HttpServletResponse reponse,
                         AuthenticationException exception) throws IOException {
        enTeteBearer.commence(requete, reponse, exception);
        ecrire(requete, reponse, HttpStatus.UNAUTHORIZED, "Authentification requise",
                "Jeton d'accès absent, invalide ou expiré.");
    }

    @Override
    public void handle(HttpServletRequest requete, HttpServletResponse reponse,
                       AccessDeniedException exception) throws IOException {
        refusBearer.handle(requete, reponse, exception);
        ecrire(requete, reponse, HttpStatus.FORBIDDEN, "Accès refusé",
                "Votre rôle ne permet pas cette action.");
    }

    private void ecrire(HttpServletRequest requete, HttpServletResponse reponse, HttpStatus statut,
                        String titre, String detail) throws IOException {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(statut, detail);
        probleme.setTitle(titre);
        probleme.setInstance(URI.create(requete.getRequestURI()));
        reponse.setStatus(statut.value());
        reponse.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        reponse.setCharacterEncoding("UTF-8");
        json.writeValue(reponse.getOutputStream(), probleme);
    }
}
