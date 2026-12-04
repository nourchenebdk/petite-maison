package fr.petitemaison.troc.annonce;

import java.net.URI;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import fr.petitemaison.troc.annonce.dto.AnnonceVue;
import fr.petitemaison.troc.annonce.dto.DemandeMasquage;
import fr.petitemaison.troc.annonce.dto.NouvelleAnnonce;
import fr.petitemaison.troc.annonce.dto.PageAnnonces;
import fr.petitemaison.troc.securite.Auteur;

/** API REST du troc. Les rôles requis sont déclarés dans SecuriteConfig (refus par défaut). */
@RestController
@RequestMapping("/api/troc/annonces")
public class AnnonceController {

    private final AnnonceService service;

    public AnnonceController(AnnonceService service) {
        this.service = service;
    }

    /** US1 (membre) : 201 + Location vers la nouvelle annonce. */
    @PostMapping
    public ResponseEntity<AnnonceVue> publier(@Valid @RequestBody NouvelleAnnonce demande,
                                              @AuthenticationPrincipal Jwt jeton) {
        Annonce annonce = service.publier(demande, Auteur.depuis(jeton));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(annonce.getId()).toUri();
        return ResponseEntity.created(location).body(AnnonceVue.de(annonce));
    }

    /** US2 (membre) : annonces publiées, paginées (taille plafonnée à 50), les plus récentes d'abord. */
    @GetMapping
    public PageAnnonces lister(
            @RequestParam(required = false) Categorie categorie,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "la page commence à 0") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "la taille minimale est 1") int taille) {
        return PageAnnonces.de(service.lister(categorie, page, taille));
    }

    /** US2 (membre) : détail d'une annonce publiée. */
    @GetMapping("/{id}")
    public AnnonceVue lire(@PathVariable UUID id) {
        return AnnonceVue.de(service.lire(id));
    }

    /** US5 (moderateur) : masque l'annonce, motif facultatif. */
    @PatchMapping("/{id}/masquer")
    public AnnonceVue masquer(@PathVariable UUID id,
                              @Valid @RequestBody(required = false) DemandeMasquage demande) {
        String motif = demande == null ? null : demande.motif();
        return AnnonceVue.de(service.masquer(id, motif));
    }
}
