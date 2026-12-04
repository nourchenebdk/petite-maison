package fr.petitemaison.notif.evenement;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import fr.petitemaison.notif.notification.NotificationService;

/**
 * Consomme troc.annonce-publiee (groupe back-notif) et déclenche les notifications (US4).
 * En cas d'erreur : réessais puis DLQ (cf. ConfigKafka). Le traitement est idempotent,
 * un message relivré par Kafka ne crée donc pas de doublon.
 */
@Component
public class ConsommateurAnnonces {

    private final NotificationService notifications;

    public ConsommateurAnnonces(NotificationService notifications) {
        this.notifications = notifications;
    }

    @KafkaListener(topics = "${notif.kafka.topic-annonce-publiee}")
    public void surAnnoncePubliee(AnnoncePubliee annonce) {
        if (annonce == null || !annonce.estComplet()) {
            throw new EvenementInvalideException("Événement annonce-publiee incomplet : " + annonce);
        }
        notifications.notifier(annonce);
    }
}
