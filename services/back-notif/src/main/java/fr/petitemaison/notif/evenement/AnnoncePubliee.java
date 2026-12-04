package fr.petitemaison.notif.evenement;

import java.time.Instant;
import java.util.UUID;

import fr.petitemaison.notif.annonce.Categorie;
import fr.petitemaison.notif.annonce.TypeAnnonce;

/**
 * Événement lu sur troc.annonce-publiee : classe propre à back-notif, calquée sur le JSON
 * publié par back-troc (le contrat est le JSON, pas le code). Les champs ajoutés plus tard
 * par back-troc sont ignorés (lecteur tolérant).
 *
 * @param auteurId "sub" Keycloak de l'auteur : sert uniquement à ne pas le notifier (US4)
 */
public record AnnoncePubliee(
        UUID id,
        String titre,
        Categorie categorie,
        TypeAnnonce type,
        String auteurId,
        Instant publieeLe) {

    /** Un événement sans ces champs ne peut pas être traité correctement : il part en DLQ. */
    public boolean estComplet() {
        return id != null && titre != null && !titre.isBlank()
                && categorie != null && type != null
                && auteurId != null && !auteurId.isBlank();
    }
}
