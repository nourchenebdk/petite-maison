package fr.petitemaison.notif.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import fr.petitemaison.notif.annonce.Categorie;
import fr.petitemaison.notif.annonce.TypeAnnonce;

class NotificationTest {

    private static final Instant T0 = Instant.parse("2026-12-04T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-04T11:00:00Z");
    private static final UUID ANNONCE = UUID.randomUUID();

    private static Notification nouvelle() {
        return Notification.creer("sub-alice", ANNONCE, "Figurine Pinhead", Categorie.FIGURINE,
                TypeAnnonce.ECHANGE, T0);
    }

    @Test
    void une_nouvelle_notification_n_est_pas_lue() {
        Notification notification = nouvelle();

        assertThat(notification.getMembreId()).isEqualTo("sub-alice");
        assertThat(notification.getAnnonceId()).isEqualTo(ANNONCE);
        assertThat(notification.getTitre()).isEqualTo("Figurine Pinhead");
        assertThat(notification.getCategorie()).isEqualTo(Categorie.FIGURINE);
        assertThat(notification.getType()).isEqualTo(TypeAnnonce.ECHANGE);
        assertThat(notification.getCreeeLe()).isEqualTo(T0);
        assertThat(notification.estLue()).isFalse();
        assertThat(notification.getLueLe()).isNull();
    }

    @Test
    void marquer_lue_conserve_la_date_de_premiere_lecture() {
        Notification notification = nouvelle();

        notification.marquerLue(T0);
        notification.marquerLue(T1);

        assertThat(notification.estLue()).isTrue();
        assertThat(notification.getLueLe()).isEqualTo(T0);
    }

    @Test
    void les_champs_obligatoires_sont_controles() {
        assertThatNullPointerException().isThrownBy(() -> Notification.creer(
                null, ANNONCE, "Titre", Categorie.BD, TypeAnnonce.DON, T0)).withMessage("membreId");
    }
}
