package fr.petitemaison.troc.annonce.dto;

import jakarta.validation.constraints.Size;

/** Corps facultatif de PATCH /api/troc/annonces/{id}/masquer (US5). */
public record DemandeMasquage(
        @Size(max = 500, message = "le motif ne doit pas dépasser 500 caractères")
        String motif) {
}
