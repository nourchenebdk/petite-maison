package fr.petitemaison.notif.interet;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** US3 (membre) : chaque membre gère ses propres centres d'intérêt, identifié par le "sub" de son jeton. */
@RestController
@RequestMapping("/api/notifications/interets")
public class InteretController {

    private final InteretService service;

    public InteretController(InteretService service) {
        this.service = service;
    }

    @GetMapping
    public CentresInteret lister(@AuthenticationPrincipal Jwt jeton) {
        return new CentresInteret(service.lister(jeton.getSubject()));
    }

    @PutMapping
    public CentresInteret definir(@Valid @RequestBody CentresInteret demande, @AuthenticationPrincipal Jwt jeton) {
        return new CentresInteret(service.definir(jeton.getSubject(), demande.categories()));
    }
}
