package fr.petitemaison.notif;

import static fr.petitemaison.notif.Jetons.SUB_NOURCHENE;
import static fr.petitemaison.notif.Jetons.alice;
import static fr.petitemaison.notif.Jetons.lilia;
import static fr.petitemaison.notif.Jetons.nourchene;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Test d'acceptation de US3 + US4 sur un vrai PostgreSQL 17 (Flyway + validation Hibernate)
 * et un vrai Kafka 4.1. Les événements sont produits en JSON brut, exactement comme back-troc
 * les publie : c'est le contrat entre les deux services qui est testé, pas une classe Java partagée.
 * Scénario de démo : alice suit FIGURINE, lilia suit BD, nourchene (l'auteur) suit aussi FIGURINE.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class ParcoursNotifIT {

    private static final String TOPIC = "troc.annonce-publiee";
    private static final String TOPIC_DLQ = "troc.annonce-publiee.dlq";
    private static final Duration DELAI = Duration.ofSeconds(30);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.1.0");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;

    /** Comme kafka-init en local : les topics existent avant le service. */
    @BeforeAll
    static void creerTopics() throws Exception {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 3, (short) 1), new NewTopic(TOPIC_DLQ, 1, (short) 1)))
                    .all().get();
        }
    }

    @Test
    void seuls_les_interesses_sont_notifies_jamais_l_auteur_et_sans_doublon() throws Exception {
        // US3 : chacun choisit ses centres d'intérêt (doublon ignoré)
        definirInterets(alice(), "[\"FIGURINE\",\"FIGURINE\"]");
        definirInterets(lilia(), "[\"BD\"]");
        definirInterets(nourchene(), "[\"FIGURINE\"]");
        mvc.perform(get("/api/notifications/interets").with(alice()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories.length()").value(1))
                .andExpect(jsonPath("$.categories[0]").value("FIGURINE"));

        // US4 : nourchene publie une FIGURINE (événement tel que back-troc l'envoie)
        UUID annonce = UUID.randomUUID();
        String evenement = evenement(annonce, "Figurine Pinhead 1987", "FIGURINE");
        envoyer("FIGURINE", evenement);

        await().atMost(DELAI).untilAsserted(() -> assertThat(annoncesNotifiees(alice())).contains(annonce));
        // le message est traité en une seule transaction : les autres membres sont fixés
        assertThat(annoncesNotifiees(lilia())).doesNotContain(annonce);      // intéressée par BD seulement
        assertThat(annoncesNotifiees(nourchene())).doesNotContain(annonce);  // auteur : jamais notifié

        // Idempotence : le même message relivré, suivi d'un témoin dans la même partition (même clé)
        envoyer("FIGURINE", evenement);
        UUID temoin = UUID.randomUUID();
        envoyer("FIGURINE", evenement(temoin, "Figurine témoin", "FIGURINE"));
        await().atMost(DELAI).untilAsserted(() -> assertThat(annoncesNotifiees(alice())).contains(temoin));
        assertThat(annoncesNotifiees(alice())).filteredOn(annonce::equals).hasSize(1);   // pas de doublon

        // Lecture : alice marque sa notification comme lue ; lilia ne peut pas y toucher (404)
        String idNotification = notificationDe(alice(), annonce).get("id").asText();
        mvc.perform(patch("/api/notifications/" + idNotification + "/lue").with(lilia()))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/notifications/" + idNotification + "/lue").with(alice()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lue").value(true));
    }

    @Test
    void un_message_illisible_ou_incomplet_part_en_dlq_sans_bloquer_la_partition() throws Exception {
        definirInterets(alice(), "[\"AFFICHE\"]");
        String illisible = "{pas du json " + UUID.randomUUID();
        UUID sansAuteur = UUID.randomUUID();
        String incomplet = """
                {"id":"%s","titre":"Affiche sans auteur","categorie":"AFFICHE","type":"DON",
                 "publieeLe":"2026-12-04T10:00:00Z"}""".formatted(sansAuteur);

        envoyer("AFFICHE", illisible);
        envoyer("AFFICHE", incomplet);
        // un message valide derrière eux, dans la même partition, est quand même traité
        UUID valide = UUID.randomUUID();
        envoyer("AFFICHE", evenement(valide, "Affiche Suspiria", "AFFICHE"));

        await().atMost(DELAI).untilAsserted(() -> assertThat(annoncesNotifiees(alice())).contains(valide));
        assertThat(annoncesNotifiees(alice())).doesNotContain(sansAuteur);

        List<ConsumerRecord<String, String>> dlq = lireDlqJusqua(2);
        // message illisible : octets d'origine ; message lisible mais incomplet : l'événement tel que lu
        assertThat(dlq).extracting(ConsumerRecord::value).contains(illisible);
        assertThat(dlq).extracting(ConsumerRecord::value).anyMatch(v -> v.contains(sansAuteur.toString()));
        assertThat(dlq).allSatisfy(message -> {
            assertThat(message.key()).isEqualTo("AFFICHE");
            assertThat(message.headers().lastHeader("kafka_dlt-exception-fqcn")).isNotNull();
        });
        assertThat(entete(dlq, sansAuteur.toString())).contains("EvenementInvalideException");
        assertThat(entete(dlq, illisible)).contains("DeserializationException");
    }

    // ------------------------------------------------------------------ outils

    private void definirInterets(RequestPostProcessor membre, String categories) throws Exception {
        mvc.perform(put("/api/notifications/interets").with(membre)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"categories\":" + categories + "}"))
                .andExpect(status().isOk());
    }

    private static String evenement(UUID id, String titre, String categorie) {
        return """
                {"id":"%s","titre":"%s","categorie":"%s","type":"ECHANGE",
                 "auteurId":"%s","publieeLe":"2026-12-04T10:00:00Z"}""".formatted(id, titre, categorie, SUB_NOURCHENE);
    }

    private static void envoyer(String cle, String valeur) throws Exception {
        Map<String, Object> config = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        try (KafkaProducer<String, String> producteur = new KafkaProducer<>(config)) {
            producteur.send(new ProducerRecord<>(TOPIC, cle, valeur)).get();
        }
    }

    private JsonNode notifications(RequestPostProcessor membre) throws Exception {
        String corps = mvc.perform(get("/api/notifications?taille=50").with(membre))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(corps).get("contenu");
    }

    private List<UUID> annoncesNotifiees(RequestPostProcessor membre) throws Exception {
        List<UUID> annonces = new ArrayList<>();
        notifications(membre).forEach(n -> annonces.add(UUID.fromString(n.get("annonceId").asText())));
        return annonces;
    }

    private JsonNode notificationDe(RequestPostProcessor membre, UUID annonce) throws Exception {
        for (JsonNode notification : notifications(membre)) {
            if (notification.get("annonceId").asText().equals(annonce.toString())) {
                return notification;
            }
        }
        throw new AssertionError("Pas de notification pour l'annonce " + annonce);
    }

    private static List<ConsumerRecord<String, String>> lireDlqJusqua(int nombre) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-dlq-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> recus = new ArrayList<>();
        try (KafkaConsumer<String, String> consommateur = new KafkaConsumer<>(config)) {
            consommateur.subscribe(List.of(TOPIC_DLQ));
            await().atMost(DELAI).until(() -> {
                consommateur.poll(Duration.ofMillis(500)).forEach(recus::add);
                return recus.size() >= nombre;
            });
        }
        return recus;
    }

    /** Classe de l'exception et de sa cause (en-têtes DLQ) du message dont la valeur contient le texte donné. */
    private static String entete(List<ConsumerRecord<String, String>> messages, String extrait) {
        ConsumerRecord<String, String> message = messages.stream()
                .filter(m -> m.value().contains(extrait)).findFirst().orElseThrow();
        StringBuilder classes = new StringBuilder();
        for (String nom : List.of("kafka_dlt-exception-fqcn", "kafka_dlt-exception-cause-fqcn")) {
            var entete = message.headers().lastHeader(nom);
            if (entete != null) {
                classes.append(new String(entete.value(), StandardCharsets.UTF_8)).append(' ');
            }
        }
        return classes.toString();
    }
}
