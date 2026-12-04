package fr.petitemaison.notif.notification;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.petitemaison.notif.evenement.AnnoncePubliee;
import fr.petitemaison.notif.interet.InteretRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/** US4 : notifier les membres intéressés par une nouvelle annonce, et leur présenter leurs notifications. */
@Service
public class NotificationService {

    /** Taille de page maximale, quelle que soit la demande du client. */
    public static final int TAILLE_MAX = 50;

    private static final Logger LOG = LoggerFactory.getLogger(NotificationService.class);
    private static final Sort PLUS_RECENTES_D_ABORD =
            Sort.by(Sort.Order.desc("creeeLe"), Sort.Order.desc("id"));

    private final NotificationRepository notifications;
    private final InteretRepository interets;
    private final MeterRegistry metriques;
    private final Clock horloge;

    public NotificationService(NotificationRepository notifications, InteretRepository interets,
                               MeterRegistry metriques, Clock horloge) {
        this.notifications = notifications;
        this.interets = interets;
        this.metriques = metriques;
        this.horloge = horloge;
    }

    /**
     * Crée une notification pour chaque membre intéressé par la catégorie, SAUF l'auteur
     * (critère US4). Idempotent : un membre déjà notifié de cette annonce ne l'est pas deux fois
     * (Kafka garantit « au moins une fois » ; la contrainte d'unicité en base reste le filet de sécurité).
     *
     * @return le nombre de notifications créées
     */
    @Transactional
    public int notifier(AnnoncePubliee annonce) {
        Instant maintenant = horloge.instant();
        List<Notification> nouvelles = interets.membresInteresses(annonce.categorie()).stream()
                .filter(membre -> !Objects.equals(membre, annonce.auteurId()))
                .filter(membre -> !notifications.existsByMembreIdAndAnnonceId(membre, annonce.id()))
                .map(membre -> Notification.creer(membre, annonce.id(), annonce.titre(),
                        annonce.categorie(), annonce.type(), maintenant))
                .toList();
        notifications.saveAll(nouvelles);

        Counter.builder("notifications.creees")
                .description("Notifications créées pour des membres intéressés (US4)")
                .tag("categorie", annonce.categorie().name())
                .register(metriques)
                .increment(nouvelles.size());
        // pas d'identifiant de membre dans les logs : le nombre suffit
        LOG.info("Annonce traitée id={} categorie={} notifications={}",
                annonce.id(), annonce.categorie(), nouvelles.size());
        return nouvelles.size();
    }

    /** Notifications du membre, les plus récentes d'abord. */
    @Transactional(readOnly = true)
    public Page<Notification> lister(String membreId, int page, int taille) {
        return notifications.findByMembreId(membreId,
                PageRequest.of(page, Math.min(taille, TAILLE_MAX), PLUS_RECENTES_D_ABORD));
    }

    /** Seul le destinataire peut marquer sa notification comme lue ; sinon 404 (on ne révèle pas qu'elle existe). */
    @Transactional
    public Notification marquerLue(UUID id, String membreId) {
        Notification notification = notifications.findByIdAndMembreId(id, membreId)
                .orElseThrow(() -> new NotificationIntrouvableException(id));
        notification.marquerLue(horloge.instant());
        return notification;
    }
}
