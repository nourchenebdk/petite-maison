package fr.petitemaison.troc.erreur;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import fr.petitemaison.troc.annonce.AnnonceIntrouvableException;

/**
 * Toutes les erreurs de l'API au format ProblemDetail (RFC 9457), en français,
 * sans stack trace ni détail technique (pas de fuite d'information, ISO 27002 8.28).
 * Les 401/403 sont produits par la couche sécurité au même format (ReponsesErreurSecurite).
 */
@RestControllerAdvice
public class GestionnaireErreurs extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(GestionnaireErreurs.class);

    @ExceptionHandler(AnnonceIntrouvableException.class)
    ProblemDetail annonceIntrouvable(AnnonceIntrouvableException exception) {
        return probleme(HttpStatus.NOT_FOUND, "Annonce introuvable",
                "Cette annonce n'existe pas ou n'est plus visible.");
    }

    /** Filet de sécurité : l'erreur est journalisée côté serveur, le client ne reçoit qu'un message générique. */
    @ExceptionHandler(Exception.class)
    ProblemDetail erreurInattendue(Exception exception) {
        LOG.error("Erreur inattendue", exception);
        return probleme(HttpStatus.INTERNAL_SERVER_ERROR, "Erreur interne",
                "Une erreur inattendue est survenue.");
    }

    /** Corps invalide (@Valid) : 400 avec la liste des champs en erreur. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> champs = new LinkedHashMap<>();
        for (FieldError erreur : exception.getBindingResult().getFieldErrors()) {
            champs.putIfAbsent(erreur.getField(), erreur.getDefaultMessage());
        }
        ProblemDetail probleme = probleme(HttpStatus.BAD_REQUEST, "Requête invalide",
                "Un ou plusieurs champs sont invalides.");
        probleme.setProperty("erreurs", champs);
        return ResponseEntity.badRequest().body(probleme);
    }

    /** Paramètres invalides (@Min sur page / taille). */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> parametres = new LinkedHashMap<>();
        exception.getParameterValidationResults().forEach(resultat -> resultat.getResolvableErrors()
                .forEach(erreur -> parametres.putIfAbsent(
                        resultat.getMethodParameter().getParameterName(), erreur.getDefaultMessage())));
        ProblemDetail probleme = probleme(HttpStatus.BAD_REQUEST, "Requête invalide",
                "Un ou plusieurs paramètres sont invalides.");
        probleme.setProperty("erreurs", parametres);
        return ResponseEntity.badRequest().body(probleme);
    }

    /** JSON mal formé ou valeur inconnue (catégorie, type) : pas de message Jackson renvoyé au client. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.badRequest().body(probleme(HttpStatus.BAD_REQUEST, "Requête invalide",
                "Corps de requête illisible, ou valeur inconnue pour la catégorie ou le type."));
    }

    /** Identifiant ou catégorie illisible dans l'URL (ex. /annonces/abc, ?categorie=VINYLE). */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.badRequest().body(probleme(HttpStatus.BAD_REQUEST, "Requête invalide",
                "Valeur invalide pour le paramètre « " + exception.getPropertyName() + " »."));
    }

    private static ProblemDetail probleme(HttpStatus statut, String titre, String detail) {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(statut, detail);
        probleme.setTitle(titre);
        return probleme;
    }
}
