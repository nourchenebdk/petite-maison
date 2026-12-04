package fr.petitemaison.troc.evenement;

import java.time.Instant;
import java.util.UUID;

import fr.petitemaison.troc.annonce.Annonce;
import fr.petitemaison.troc.annonce.Categorie;
import fr.petitemaison.troc.annonce.TypeAnnonce;

/**
 * Événement publié sur le topic troc.annonce-publiee, consommé par back-notif (US4).
 * Minimisation des données (RGPD, art. 5.1.c) : seul ce qui sert à notifier les membres
 * intéressés est transmis. Pas de description, pas d'identité de l'auteur.
 */
public record AnnoncePubliee(
        UUID id,
        String titre,
        Categorie categorie,
        TypeAnnonce type,
        Instant publieeLe) {

    public static AnnoncePubliee de(Annonce annonce) {
        return new AnnoncePubliee(
                annonce.getId(),
                annonce.getTitre(),
                annonce.getCategorie(),
                annonce.getType(),
                annonce.getPublieeLe());
    }
}
