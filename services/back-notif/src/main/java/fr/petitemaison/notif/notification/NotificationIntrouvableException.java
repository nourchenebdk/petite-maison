package fr.petitemaison.notif.notification;

import java.util.UUID;

/** Notification inexistante, ou appartenant à un autre membre. Traduite en 404 dans les deux cas. */
public class NotificationIntrouvableException extends RuntimeException {

    public NotificationIntrouvableException(UUID id) {
        super("Notification introuvable : " + id);
    }
}
