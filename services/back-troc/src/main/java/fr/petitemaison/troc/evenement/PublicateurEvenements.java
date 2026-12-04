package fr.petitemaison.troc.evenement;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Envoie l'événement sur Kafka APRÈS le commit en base : une annonce annulée
 * (rollback) ne déclenche jamais de notification.
 * Clé = catégorie : toutes les annonces d'une catégorie vont dans la même partition (ordre garanti).
 *
 * Limite assumée (KISS) : si Kafka est indisponible au moment du commit, l'événement est perdu
 * et l'erreur est journalisée. Évolution possible : pattern outbox transactionnel.
 */
@Component
public class PublicateurEvenements {

    private static final Logger LOG = LoggerFactory.getLogger(PublicateurEvenements.class);

    private final KafkaTemplate<String, Object> kafka;
    private final String topic;

    public PublicateurEvenements(KafkaTemplate<String, Object> kafka,
                                 @Value("${troc.kafka.topic-annonce-publiee}") String topic) {
        this.kafka = kafka;
        this.topic = topic;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void surAnnoncePubliee(AnnoncePubliee evenement) {
        kafka.send(topic, evenement.categorie().name(), evenement)
                .whenComplete((resultat, erreur) -> {
                    if (erreur != null) {
                        LOG.error("Échec d'envoi de l'événement annonce-publiee id={} categorie={}",
                                evenement.id(), evenement.categorie(), erreur);
                    } else {
                        LOG.info("Événement annonce-publiee envoyé id={} categorie={} partition={}",
                                evenement.id(), evenement.categorie(),
                                resultat.getRecordMetadata().partition());
                    }
                });
    }
}
