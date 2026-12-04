package fr.petitemaison.troc.evenement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import fr.petitemaison.troc.annonce.Categorie;
import fr.petitemaison.troc.annonce.TypeAnnonce;

@ExtendWith(MockitoExtension.class)
class PublicateurEvenementsTest {

    private static final String TOPIC = "troc.annonce-publiee";
    private static final AnnoncePubliee EVENEMENT = new AnnoncePubliee(UUID.randomUUID(), "Figurine Freddy",
            Categorie.FIGURINE, TypeAnnonce.ECHANGE, Instant.parse("2026-12-04T10:00:00Z"));

    @Mock
    private KafkaTemplate<String, Object> kafka;

    @Test
    void l_evenement_est_envoye_sur_le_topic_avec_la_categorie_pour_cle() {
        RecordMetadata metadonnees = new RecordMetadata(new TopicPartition(TOPIC, 1), 0, 0, 0, 0, 0);
        when(kafka.send(TOPIC, "FIGURINE", EVENEMENT)).thenReturn(CompletableFuture.completedFuture(
                new SendResult<>(new ProducerRecord<>(TOPIC, "FIGURINE", EVENEMENT), metadonnees)));

        new PublicateurEvenements(kafka, TOPIC).surAnnoncePubliee(EVENEMENT);

        verify(kafka).send(TOPIC, "FIGURINE", EVENEMENT);
    }

    @Test
    void un_echec_d_envoi_est_journalise_sans_faire_echouer_la_publication() {
        when(kafka.send(TOPIC, "FIGURINE", EVENEMENT))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker indisponible")));

        new PublicateurEvenements(kafka, TOPIC).surAnnoncePubliee(EVENEMENT);

        verify(kafka).send(TOPIC, "FIGURINE", EVENEMENT);
    }

    @Test
    void l_evenement_ne_contient_ni_description_ni_identite_de_l_auteur() {
        assertThat(Arrays.stream(AnnoncePubliee.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly("id", "titre", "categorie", "type", "publieeLe")
                .doesNotContain("description", "auteurId", "auteurPseudo");
    }
}
