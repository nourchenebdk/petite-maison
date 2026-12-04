package fr.petitemaison.notif.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import fr.petitemaison.notif.annonce.Categorie;
import fr.petitemaison.notif.annonce.TypeAnnonce;
import fr.petitemaison.notif.evenement.AnnoncePubliee;
import fr.petitemaison.notif.interet.InteretRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    private static final Instant MAINTENANT = Instant.parse("2026-12-04T10:00:00Z");
    private static final String NOURCHENE = "sub-nourchene";
    private static final String ALICE = "sub-alice";
    private static final String BOB = "sub-bob";
    private static final AnnoncePubliee FIGURINE_DE_NOURCHENE = new AnnoncePubliee(UUID.randomUUID(),
            "Figurine Pinhead", Categorie.FIGURINE, TypeAnnonce.ECHANGE, NOURCHENE, MAINTENANT);

    @Mock
    private NotificationRepository notifications;
    @Mock
    private InteretRepository interets;

    private final SimpleMeterRegistry metriques = new SimpleMeterRegistry();
    @SuppressWarnings("unchecked")
    private final ArgumentCaptor<List<Notification>> captureur = ArgumentCaptor.forClass(List.class);
    private NotificationService service;

    @BeforeEach
    void preparer() {
        service = new NotificationService(notifications, interets, metriques, Clock.fixed(MAINTENANT, ZoneOffset.UTC));
    }

    @Test
    void notifie_les_membres_interesses_sauf_l_auteur() {
        when(interets.membresInteresses(Categorie.FIGURINE)).thenReturn(List.of(ALICE, NOURCHENE, BOB));

        assertThat(service.notifier(FIGURINE_DE_NOURCHENE)).isEqualTo(2);

        verify(notifications).saveAll(captureur.capture());
        assertThat(captureur.getValue()).extracting(Notification::getMembreId).containsExactly(ALICE, BOB);
        assertThat(captureur.getValue()).allSatisfy(n -> {
            assertThat(n.getAnnonceId()).isEqualTo(FIGURINE_DE_NOURCHENE.id());
            assertThat(n.getTitre()).isEqualTo("Figurine Pinhead");
            assertThat(n.getCreeeLe()).isEqualTo(MAINTENANT);
        });
        assertThat(metriques.get("notifications.creees").tag("categorie", "FIGURINE").counter().count())
                .isEqualTo(2.0);
    }

    @Test
    void un_membre_deja_notifie_de_cette_annonce_ne_l_est_pas_deux_fois() {
        when(interets.membresInteresses(Categorie.FIGURINE)).thenReturn(List.of(ALICE, BOB));
        when(notifications.existsByMembreIdAndAnnonceId(ALICE, FIGURINE_DE_NOURCHENE.id())).thenReturn(true);

        assertThat(service.notifier(FIGURINE_DE_NOURCHENE)).isEqualTo(1);

        verify(notifications).saveAll(captureur.capture());
        assertThat(captureur.getValue()).extracting(Notification::getMembreId).containsExactly(BOB);
    }

    @Test
    void personne_d_interesse_aucune_notification() {
        when(interets.membresInteresses(Categorie.FIGURINE)).thenReturn(List.of(NOURCHENE));

        assertThat(service.notifier(FIGURINE_DE_NOURCHENE)).isZero();

        verify(notifications).saveAll(captureur.capture());
        assertThat(captureur.getValue()).isEmpty();
    }

    @Test
    void lister_plafonne_la_taille_et_trie_par_date_decroissante() {
        Page<Notification> attendu = new PageImpl<>(List.of());
        when(notifications.findByMembreId(eq(ALICE), any())).thenReturn(attendu);

        assertThat(service.lister(ALICE, 1, 500)).isSameAs(attendu);

        ArgumentCaptor<Pageable> pagination = ArgumentCaptor.forClass(Pageable.class);
        verify(notifications).findByMembreId(eq(ALICE), pagination.capture());
        assertThat(pagination.getValue().getPageNumber()).isEqualTo(1);
        assertThat(pagination.getValue().getPageSize()).isEqualTo(NotificationService.TAILLE_MAX);
        assertThat(pagination.getValue().getSort().getOrderFor("creeeLe").getDirection())
                .isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void marquer_lue_sa_propre_notification() {
        UUID id = UUID.randomUUID();
        Notification notification = Notification.creer(ALICE, UUID.randomUUID(), "Titre", Categorie.BD,
                TypeAnnonce.DON, MAINTENANT.minusSeconds(60));
        when(notifications.findByIdAndMembreId(id, ALICE)).thenReturn(Optional.of(notification));

        assertThat(service.marquerLue(id, ALICE).getLueLe()).isEqualTo(MAINTENANT);
    }

    @Test
    void marquer_lue_la_notification_d_un_autre_membre_leve_introuvable() {
        UUID id = UUID.randomUUID();
        when(notifications.findByIdAndMembreId(id, BOB)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.marquerLue(id, BOB))
                .isInstanceOf(NotificationIntrouvableException.class)
                .hasMessageContaining(id.toString());
    }
}
