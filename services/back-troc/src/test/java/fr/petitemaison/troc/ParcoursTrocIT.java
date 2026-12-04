package fr.petitemaison.troc;

import static fr.petitemaison.troc.Jetons.alice;
import static fr.petitemaison.troc.Jetons.emilie;
import static fr.petitemaison.troc.Jetons.nourchene;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import fr.petitemaison.troc.annonce.AnnonceRepository;
import fr.petitemaison.troc.annonce.AnnonceService;
import fr.petitemaison.troc.annonce.Categorie;
import fr.petitemaison.troc.annonce.TypeAnnonce;
import fr.petitemaison.troc.annonce.dto.NouvelleAnnonce;
import fr.petitemaison.troc.securite.Auteur;

/**
 * Test d'acceptation de bout en bout du back-troc, sur un vrai PostgreSQL 17 (schéma créé par Flyway,
 * validé par Hibernate) et un vrai broker Kafka 4.1 (mêmes images que docker-compose.yml).
 * Parcours : nourchene publie, l'événement arrive sur Kafka, alice liste, emilie masque,
 * l'annonce disparaît.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class ParcoursTrocIT {

    private static final String TOPIC = "troc.annonce-publiee";
    private static final Duration DELAI_KAFKA = Duration.ofSeconds(20);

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
    @Autowired
    private AnnonceService service;
    @Autowired
    private AnnonceRepository annonces;
    @Autowired
    private TransactionTemplate transaction;

    /** Comme kafka-init en local : le topic existe avant le service (3 partitions). */
    @BeforeAll
    static void creerTopic() throws Exception {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 3, (short) 1))).all().get();
        }
    }

    @Test
    void publier_notifier_lister_masquer() throws Exception {
        // US1 : nourchene publie une annonce FIGURINE
        String reponse = mvc.perform(post("/api/troc/annonces").with(nourchene())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"titre":"Figurine Pinhead 1987","description":"Édition limitée, n° 112/500",
                                 "categorie":"FIGURINE","type":"ECHANGE"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.statut").value("PUBLIEE"))
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(reponse).get("id").asText();

        // Événement Kafka reçu : clé = catégorie, identifiant opaque de l'auteur (US4 « sauf l'auteur »),
        // ni description ni pseudo
        ConsumerRecord<String, String> message = lireJusqua(m -> m.value().contains(id)).getLast();
        assertThat(message.key()).isEqualTo("FIGURINE");
        JsonNode evenement = json.readTree(message.value());
        assertThat(evenement.get("titre").asText()).isEqualTo("Figurine Pinhead 1987");
        assertThat(evenement.get("type").asText()).isEqualTo("ECHANGE");
        assertThat(Instant.parse(evenement.get("publieeLe").asText())).isNotNull();   // ISO-8601
        assertThat(evenement.get("auteurId").asText()).isEqualTo(Jetons.SUB_NOURCHENE);
        assertThat(evenement.has("description")).isFalse();
        assertThat(evenement.has("auteurPseudo")).isFalse();
        assertThat(message.headers().lastHeader("__TypeId__")).isNull();

        // US2 : alice voit l'annonce dans la liste FIGURINE et peut l'ouvrir
        mvc.perform(get("/api/troc/annonces?categorie=FIGURINE").with(alice()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contenu[?(@.id == '" + id + "')].auteurPseudo").value("nourchene"));
        mvc.perform(get("/api/troc/annonces/" + id).with(alice()))
                .andExpect(status().isOk());

        // US5 : alice ne peut pas masquer, emilie (modératrice) le peut
        mvc.perform(patch("/api/troc/annonces/" + id + "/masquer").with(alice()))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/troc/annonces/" + id + "/masquer").with(emilie())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motif\":\"Doublon\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("MASQUEE"));

        // L'annonce masquée n'apparaît plus et n'est plus lisible
        mvc.perform(get("/api/troc/annonces?categorie=FIGURINE&taille=50").with(alice()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contenu[?(@.id == '" + id + "')]").isEmpty());
        mvc.perform(get("/api/troc/annonces/" + id).with(alice()))
                .andExpect(status().isNotFound());
    }

    @Test
    void aucun_evenement_n_est_envoye_si_la_transaction_est_annulee() {
        Auteur nourchene = new Auteur(Jetons.SUB_NOURCHENE, "nourchene");
        String titreAnnule = "Affiche annulée " + UUID.randomUUID();

        transaction.executeWithoutResult(statut -> {
            service.publier(new NouvelleAnnonce(titreAnnule, "x", Categorie.AFFICHE, TypeAnnonce.DON), nourchene);
            statut.setRollbackOnly();
        });
        // Témoin : même catégorie, donc même partition ; l'ordre des messages y est garanti
        UUID temoin = service.publier(
                new NouvelleAnnonce("Affiche témoin", "x", Categorie.AFFICHE, TypeAnnonce.DON), nourchene).getId();

        List<ConsumerRecord<String, String>> recus = lireJusqua(m -> m.value().contains(temoin.toString()));

        assertThat(recus).noneMatch(m -> m.value().contains(titreAnnule));
        assertThat(annonces.findAll()).noneMatch(a -> a.getTitre().equals(titreAnnule));
    }

    /** Lit le topic depuis le début jusqu'au premier message vérifiant la condition (inclus). */
    private static List<ConsumerRecord<String, String>> lireJusqua(Predicate<ConsumerRecord<String, String>> condition) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> recus = new ArrayList<>();
        Instant limite = Instant.now().plus(DELAI_KAFKA);
        try (KafkaConsumer<String, String> consommateur = new KafkaConsumer<>(config)) {
            consommateur.subscribe(List.of(TOPIC));
            while (Instant.now().isBefore(limite)) {
                for (ConsumerRecord<String, String> message : consommateur.poll(Duration.ofMillis(500))) {
                    recus.add(message);
                    if (condition.test(message)) {
                        return recus;
                    }
                }
            }
        }
        throw new AssertionError("Message attendu non reçu sur " + TOPIC + " en " + DELAI_KAFKA.toSeconds() + " s");
    }
}
