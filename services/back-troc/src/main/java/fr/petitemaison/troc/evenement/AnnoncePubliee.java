package fr.petitemaison.troc.evenement;

import java.time.Instant;
import java.util.UUID;

import fr.petitemaison.troc.annonce.Annonce;
import fr.petitemaison.troc.annonce.Categorie;
import fr.petitemaison.troc.annonce.TypeAnnonce;

/**
 * Événement publié sur le topic troc.annonce-publiee, consommé par back-notif (US4).
 *
 * <p>Minimisation des données (RGPD, art. 5.1.c) : seul ce qui sert à notifier les membres
 * intéressés est transmis. La description et le pseudo ne sont pas envoyés.
 *
 * <p>{@code auteurId} est le « sub » Keycloak, un identifiant technique opaque (UUID) :
 * <ul>
 *   <li>nécessaire : back-notif en a besoin pour appliquer le critère US4 « sauf l'auteur »
 *       (on ne notifie pas l'auteur de sa propre annonce) ;</li>
 *   <li>non nominatif : ni nom, ni pseudo, ni e-mail. Il ne permet de retrouver la personne
 *       qu'avec l'annuaire Keycloak, dont back-notif n'a pas les droits d'administration.
 *       C'est une donnée pseudonymisée (RGPD, art. 4.5), qui reste une donnée personnelle :
 *       son envoi se justifie par cette finalité précise, pas par une anonymisation ;</li>
 *   <li>confiné : il circule uniquement sur le réseau interne « backend » (Kafka n'est pas
 *       exposé) et n'est jamais renvoyé par l'API publique, qui n'affiche que le pseudo.</li>
 * </ul>
 */
public record AnnoncePubliee(
        UUID id,
        String titre,
        Categorie categorie,
        TypeAnnonce type,
        String auteurId,
        Instant publieeLe) {

    public static AnnoncePubliee de(Annonce annonce) {
        return new AnnoncePubliee(
                annonce.getId(),
                annonce.getTitre(),
                annonce.getCategorie(),
                annonce.getType(),
                annonce.getAuteurId(),
                annonce.getPublieeLe());
    }
}
