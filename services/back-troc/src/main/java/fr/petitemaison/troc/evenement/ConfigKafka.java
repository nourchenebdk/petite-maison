package fr.petitemaison.troc.evenement;

import org.springframework.boot.autoconfigure.kafka.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.support.serializer.JsonSerializer;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Contrat JSON des événements identique à celui de l'API REST : même ObjectMapper Spring,
 * donc dates ISO-8601 ("2026-12-04T10:00:00Z") et non un nombre de secondes.
 * Pas d'en-tête __TypeId__ : le consommateur dépend du JSON, pas des classes Java de back-troc.
 */
@Configuration
public class ConfigKafka {

    @Bean
    @SuppressWarnings("unchecked")
    DefaultKafkaProducerFactoryCustomizer serialiseurJson(ObjectMapper json) {
        return fabrique -> ((DefaultKafkaProducerFactory<String, Object>) fabrique)
                .setValueSerializerSupplier(() -> new JsonSerializer<Object>(json).noTypeInfo());
    }
}
