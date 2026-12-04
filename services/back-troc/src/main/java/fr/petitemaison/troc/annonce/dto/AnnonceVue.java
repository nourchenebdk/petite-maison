package fr.petitemaison.troc.annonce.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import fr.petitemaison.troc.annonce.Annonce;
import fr.petitemaison.troc.annonce.Categorie;
import fr.petitemaison.troc.annonce.StatutAnnonce;
import fr.petitemaison.troc.annonce.TypeAnnonce;

/**
 * Représentation publique d'une annonce. L'auteur n'apparaît que par son pseudo :
 * l'identifiant Keycloak n'a pas de champ ici, il ne peut donc pas fuiter.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AnnonceVue(
        UUID id,
        String titre,
        String description,
        Categorie categorie,
        TypeAnnonce type,
        StatutAnnonce statut,
        String auteurPseudo,
        Instant publieeLe,
        Instant masqueeLe,
        String motifMasquage) {

    public static AnnonceVue de(Annonce annonce) {
        return new AnnonceVue(
                annonce.getId(),
                annonce.getTitre(),
                annonce.getDescription(),
                annonce.getCategorie(),
                annonce.getType(),
                annonce.getStatut(),
                annonce.getAuteurPseudo(),
                annonce.getPublieeLe(),
                annonce.getMasqueeLe(),
                annonce.getMotifMasquage());
    }
}
