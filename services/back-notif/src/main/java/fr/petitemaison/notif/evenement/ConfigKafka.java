package fr.petitemaison.notif.evenement;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.kafka.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Fiabilité de la consommation :
 * <ul>
 *   <li>erreur passagère (base indisponible...) : 3 tentatives espacées d'une seconde ;</li>
 *   <li>puis, ou immédiatement si le message est illisible ou incomplet : envoi sur la DLQ
 *       troc.annonce-publiee.dlq, avec la cause dans les en-têtes, et passage au message suivant.
 *       Une partition n'est donc jamais bloquée par un message empoisonné.</li>
 * </ul>
 * Contenu en DLQ : un message illisible y est copié octet pour octet ; un message lisible mais
 * refusé (incomplet, erreur persistante) y est republié tel que back-notif l'a lu (JSON).
 * La clé (catégorie) et la cause (en-têtes kafka_dlt-*) sont conservées dans les deux cas.
 */
@Configuration
public class ConfigKafka {

    /** Nombre de tentatives au total (1 + 2 réessais). */
    static final long TENTATIVES = 3;

    /**
     * Le producteur ne sert qu'à la DLQ : il doit renvoyer soit les octets bruts d'un message illisible,
     * soit l'événement lu (JSON via l'ObjectMapper Spring, dates ISO-8601, sans en-tête de type).
     */
    @Bean
    @SuppressWarnings("unchecked")
    DefaultKafkaProducerFactoryCustomizer serialiseurDlq(ObjectMapper json) {
        Map<Class<?>, Serializer<?>> parType = new LinkedHashMap<>();
        parType.put(byte[].class, new ByteArraySerializer());
        parType.put(Object.class, new JsonSerializer<Object>(json).noTypeInfo());
        return fabrique -> ((DefaultKafkaProducerFactory<String, Object>) fabrique)
                .setValueSerializerSupplier(() -> new DelegatingByTypeSerializer(parType, true));
    }

    @Bean
    DefaultErrorHandler gestionnaireErreursKafka(KafkaTemplate<String, Object> kafka,
                                                 @Value("${notif.kafka.topic-dlq}") String topicDlq) {
        // partition négative : Kafka choisit la partition de la DLQ
        DeadLetterPublishingRecoverer versDlq = new DeadLetterPublishingRecoverer(kafka,
                (message, erreur) -> new TopicPartition(topicDlq, -1));
        DefaultErrorHandler gestionnaire = new DefaultErrorHandler(versDlq, new FixedBackOff(1000L, TENTATIVES - 1));
        // les erreurs de désérialisation sont déjà non réessayables par défaut
        gestionnaire.addNotRetryableExceptions(EvenementInvalideException.class);
        return gestionnaire;
    }
}
