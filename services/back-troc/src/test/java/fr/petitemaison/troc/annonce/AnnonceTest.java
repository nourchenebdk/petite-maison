package fr.petitemaison.troc.annonce;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class AnnonceTest {

    private static final Instant T0 = Instant.parse("2026-12-04T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-04T11:00:00Z");

    private static Annonce figurine() {
        return Annonce.publier("Figurine Freddy 1984", "Boîte d'origine, très bon état",
                Categorie.FIGURINE, TypeAnnonce.ECHANGE, "sub-1", "nourchene", T0);
    }

    @Test
    void une_annonce_publiee_est_visible_et_porte_son_auteur() {
        Annonce annonce = figurine();

        assertThat(annonce.getStatut()).isEqualTo(StatutAnnonce.PUBLIEE);
        assertThat(annonce.estPubliee()).isTrue();
        assertThat(annonce.getTitre()).isEqualTo("Figurine Freddy 1984");
        assertThat(annonce.getDescription()).isEqualTo("Boîte d'origine, très bon état");
        assertThat(annonce.getCategorie()).isEqualTo(Categorie.FIGURINE);
        assertThat(annonce.getType()).isEqualTo(TypeAnnonce.ECHANGE);
        assertThat(annonce.getAuteurId()).isEqualTo("sub-1");
        assertThat(annonce.getAuteurPseudo()).isEqualTo("nourchene");
        assertThat(annonce.getPublieeLe()).isEqualTo(T0);
        assertThat(annonce.getMasqueeLe()).isNull();
        assertThat(annonce.getMotifMasquage()).isNull();
    }

    @Test
    void masquer_change_le_statut_et_conserve_la_date_et_le_motif() {
        Annonce annonce = figurine();

        annonce.masquer("Objet contrefait", T1);

        assertThat(annonce.getStatut()).isEqualTo(StatutAnnonce.MASQUEE);
        assertThat(annonce.estPubliee()).isFalse();
        assertThat(annonce.getMasqueeLe()).isEqualTo(T1);
        assertThat(annonce.getMotifMasquage()).isEqualTo("Objet contrefait");
    }

    @Test
    void masquer_sans_motif_est_autorise() {
        Annonce annonce = figurine();

        annonce.masquer(null, T1);

        assertThat(annonce.getStatut()).isEqualTo(StatutAnnonce.MASQUEE);
        assertThat(annonce.getMotifMasquage()).isNull();
    }

    @Test
    void masquer_deux_fois_ne_modifie_pas_le_premier_masquage() {
        Annonce annonce = figurine();
        annonce.masquer("premier motif", T0);

        annonce.masquer("second motif", T1);

        assertThat(annonce.getMasqueeLe()).isEqualTo(T0);
        assertThat(annonce.getMotifMasquage()).isEqualTo("premier motif");
    }

    @Test
    void les_champs_obligatoires_sont_controles() {
        assertThatNullPointerException().isThrownBy(() -> Annonce.publier(
                "Titre", "Description", null, TypeAnnonce.DON, "sub-1", "nourchene", T0))
                .withMessage("categorie");
    }
}
