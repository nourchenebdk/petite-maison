package fr.petitemaison.notif.evenement;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import fr.petitemaison.notif.annonce.Categorie;
import fr.petitemaison.notif.annonce.TypeAnnonce;
import fr.petitemaison.notif.notification.NotificationService;

@ExtendWith(MockitoExtension.class)
class ConsommateurAnnoncesTest {

    private static final UUID ID = UUID.randomUUID();
    private static final Instant DATE = Instant.parse("2026-12-04T10:00:00Z");

    @Mock
    private NotificationService notifications;

    @Test
    void un_evenement_complet_declenche_les_notifications() {
        AnnoncePubliee annonce = new AnnoncePubliee(ID, "Figurine", Categorie.FIGURINE, TypeAnnonce.DON, "sub-1", DATE);

        new ConsommateurAnnonces(notifications).surAnnoncePubliee(annonce);

        verify(notifications).notifier(annonce);
    }

    static Object[] evenementsIncomplets() {
        return new Object[] {
                null,
                new AnnoncePubliee(null, "Figurine", Categorie.FIGURINE, TypeAnnonce.DON, "sub-1", DATE),
                new AnnoncePubliee(ID, " ", Categorie.FIGURINE, TypeAnnonce.DON, "sub-1", DATE),
                new AnnoncePubliee(ID, null, Categorie.FIGURINE, TypeAnnonce.DON, "sub-1", DATE),
                new AnnoncePubliee(ID, "Figurine", null, TypeAnnonce.DON, "sub-1", DATE),
                new AnnoncePubliee(ID, "Figurine", Categorie.FIGURINE, null, "sub-1", DATE),
                // sans auteurId, le critère US4 « sauf l'auteur » ne peut pas être garanti
                new AnnoncePubliee(ID, "Figurine", Categorie.FIGURINE, TypeAnnonce.DON, null, DATE),
                new AnnoncePubliee(ID, "Figurine", Categorie.FIGURINE, TypeAnnonce.DON, "", DATE),
        };
    }

    @ParameterizedTest
    @MethodSource("evenementsIncomplets")
    void un_evenement_incomplet_est_rejete_pour_partir_en_dlq(AnnoncePubliee annonce) {
        assertThatThrownBy(() -> new ConsommateurAnnonces(notifications).surAnnoncePubliee(annonce))
                .isInstanceOf(EvenementInvalideException.class);

        verifyNoInteractions(notifications);
    }
}
