package fr.petitemaison.troc.annonce.dto;

import java.util.List;

import org.springframework.data.domain.Page;

import fr.petitemaison.troc.annonce.Annonce;

/** Page de résultats de GET /api/troc/annonces (format stable, indépendant de Spring Data). */
public record PageAnnonces(
        List<AnnonceVue> contenu,
        int page,
        int taille,
        long totalElements,
        int totalPages) {

    public static PageAnnonces de(Page<Annonce> page) {
        return new PageAnnonces(
                page.getContent().stream().map(AnnonceVue::de).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
