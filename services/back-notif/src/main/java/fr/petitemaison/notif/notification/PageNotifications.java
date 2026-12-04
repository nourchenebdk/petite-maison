package fr.petitemaison.notif.notification;

import java.util.List;

import org.springframework.data.domain.Page;

/** Page de résultats de GET /api/notifications (format stable, indépendant de Spring Data). */
public record PageNotifications(
        List<NotificationVue> contenu,
        int page,
        int taille,
        long totalElements,
        int totalPages) {

    public static PageNotifications de(Page<Notification> page) {
        return new PageNotifications(
                page.getContent().stream().map(NotificationVue::de).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
