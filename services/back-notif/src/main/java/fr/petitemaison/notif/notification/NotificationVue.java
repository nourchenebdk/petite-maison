package fr.petitemaison.notif.notification;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import fr.petitemaison.notif.annonce.Categorie;
import fr.petitemaison.notif.annonce.TypeAnnonce;

/**
 * Représentation d'une notification pour son destinataire. Pas d'identifiant de membre :
 * le destinataire est implicite (c'est le membre connecté). annonceId permet d'ouvrir
 * l'annonce via GET /api/troc/annonces/{annonceId}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotificationVue(
        UUID id,
        UUID annonceId,
        String titre,
        Categorie categorie,
        TypeAnnonce type,
        Instant creeeLe,
        boolean lue,
        Instant lueLe) {

    public static NotificationVue de(Notification notification) {
        return new NotificationVue(
                notification.getId(),
                notification.getAnnonceId(),
                notification.getTitre(),
                notification.getCategorie(),
                notification.getType(),
                notification.getCreeeLe(),
                notification.estLue(),
                notification.getLueLe());
    }
}
