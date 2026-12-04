package fr.petitemaison.notif.evenement;

/**
 * Événement lisible mais incomplet (champ obligatoire absent, auteurId compris).
 * Réessayer ne servirait à rien : il est envoyé directement en DLQ.
 */
public class EvenementInvalideException extends RuntimeException {

    public EvenementInvalideException(String message) {
        super(message);
    }
}
