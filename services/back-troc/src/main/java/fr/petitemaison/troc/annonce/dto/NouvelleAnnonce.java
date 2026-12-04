package fr.petitemaison.troc.annonce.dto;

import fr.petitemaison.troc.annonce.Categorie;
import fr.petitemaison.troc.annonce.TypeAnnonce;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Corps de POST /api/troc/annonces (US1). Tous les champs sont obligatoires. */
public record NouvelleAnnonce(
        @NotBlank(message = "le titre est obligatoire")
        @Size(min = 3, max = 100, message = "le titre doit contenir entre 3 et 100 caractères")
        String titre,

        @NotBlank(message = "la description est obligatoire")
        @Size(max = 2000, message = "la description ne doit pas dépasser 2000 caractères")
        String description,

        @NotNull(message = "la catégorie est obligatoire")
        Categorie categorie,

        @NotNull(message = "le type (ECHANGE ou DON) est obligatoire")
        TypeAnnonce type) {
}
