package fr.petitemaison.troc.annonce;

import java.util.UUID;

/** L'annonce n'existe pas, ou n'est pas visible (masquée). Traduite en 404. */
public class AnnonceIntrouvableException extends RuntimeException {

    public AnnonceIntrouvableException(UUID id) {
        super("Annonce introuvable : " + id);
    }
}
