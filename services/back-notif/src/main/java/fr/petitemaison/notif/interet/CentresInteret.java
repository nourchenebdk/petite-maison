package fr.petitemaison.notif.interet;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import fr.petitemaison.notif.annonce.Categorie;

/** Corps de PUT et réponse de GET /api/notifications/interets (US3). Les doublons sont ignorés. */
public record CentresInteret(
        @NotNull(message = "la liste des catégories est obligatoire (vide pour tout retirer)")
        List<@NotNull(message = "catégorie vide") Categorie> categories) {
}
