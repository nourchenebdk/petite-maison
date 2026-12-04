package fr.petitemaison.notif.notification;

import java.util.UUID;

import jakarta.validation.constraints.Min;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** US4 (membre) : chaque membre ne voit que ses propres notifications. */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public PageNotifications lister(
            @AuthenticationPrincipal Jwt jeton,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "la page commence à 0") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "la taille minimale est 1") int taille) {
        return PageNotifications.de(service.lister(jeton.getSubject(), page, taille));
    }

    @PatchMapping("/{id}/lue")
    public NotificationVue marquerLue(@PathVariable UUID id, @AuthenticationPrincipal Jwt jeton) {
        return NotificationVue.de(service.marquerLue(id, jeton.getSubject()));
    }
}
