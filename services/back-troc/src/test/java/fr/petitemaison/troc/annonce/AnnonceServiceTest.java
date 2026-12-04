package fr.petitemaison.troc.annonce;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import fr.petitemaison.troc.annonce.dto.NouvelleAnnonce;
import fr.petitemaison.troc.evenement.AnnoncePubliee;
import fr.petitemaison.troc.securite.Auteur;

@ExtendWith(MockitoExtension.class)
class AnnonceServiceTest {

    private static final Instant MAINTENANT = Instant.parse("2026-12-04T10:00:00Z");

    @Mock
    private AnnonceRepository annonces;
    @Mock
    private ApplicationEventPublisher evenements;

    private AnnonceService service;

    @BeforeEach
    void preparer() {
        service = new AnnonceService(annonces, evenements, Clock.fixed(MAINTENANT, ZoneOffset.UTC));
    }

    @Test
    void publier_enregistre_l_annonce_et_emet_l_evenement() {
        UUID id = UUID.randomUUID();
        when(annonces.save(any(Annonce.class))).thenAnswer(invocation -> {
            Annonce annonce = invocation.getArgument(0);
            ReflectionTestUtils.setField(annonce, "id", id);   // simule l'id généré par JPA
            return annonce;
        });

        Annonce annonce = service.publier(
                new NouvelleAnnonce("Figurine Freddy", "Très bon état", Categorie.FIGURINE, TypeAnnonce.DON),
                new Auteur("sub-1", "nourchene"));

        assertThat(annonce.getStatut()).isEqualTo(StatutAnnonce.PUBLIEE);
        assertThat(annonce.getAuteurId()).isEqualTo("sub-1");
        assertThat(annonce.getAuteurPseudo()).isEqualTo("nourchene");
        assertThat(annonce.getPublieeLe()).isEqualTo(MAINTENANT);

        ArgumentCaptor<AnnoncePubliee> evenement = ArgumentCaptor.forClass(AnnoncePubliee.class);
        verify(evenements).publishEvent(evenement.capture());
        assertThat(evenement.getValue()).isEqualTo(new AnnoncePubliee(
                id, "Figurine Freddy", Categorie.FIGURINE, TypeAnnonce.DON, "sub-1", MAINTENANT));
    }

    @Test
    void lister_sans_categorie_renvoie_les_annonces_publiees_les_plus_recentes_d_abord() {
        Page<Annonce> attendu = new PageImpl<>(List.of());
        when(annonces.findByStatut(any(), any())).thenReturn(attendu);

        assertThat(service.lister(null, 2, 10)).isSameAs(attendu);

        ArgumentCaptor<Pageable> pagination = ArgumentCaptor.forClass(Pageable.class);
        verify(annonces).findByStatut(org.mockito.ArgumentMatchers.eq(StatutAnnonce.PUBLIEE), pagination.capture());
        assertThat(pagination.getValue().getPageNumber()).isEqualTo(2);
        assertThat(pagination.getValue().getPageSize()).isEqualTo(10);
        assertThat(pagination.getValue().getSort().getOrderFor("publieeLe").getDirection())
                .isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void lister_par_categorie_plafonne_la_taille_de_page_a_50() {
        when(annonces.findByStatutAndCategorie(any(), any(), any())).thenReturn(new PageImpl<>(List.of()));

        service.lister(Categorie.BD, 0, 1000);

        ArgumentCaptor<Pageable> pagination = ArgumentCaptor.forClass(Pageable.class);
        verify(annonces).findByStatutAndCategorie(
                org.mockito.ArgumentMatchers.eq(StatutAnnonce.PUBLIEE),
                org.mockito.ArgumentMatchers.eq(Categorie.BD),
                pagination.capture());
        assertThat(pagination.getValue().getPageSize()).isEqualTo(AnnonceService.TAILLE_MAX);
    }

    @Test
    void lire_une_annonce_publiee() {
        UUID id = UUID.randomUUID();
        Annonce annonce = annonceDe("nourchene");
        when(annonces.findByIdAndStatut(id, StatutAnnonce.PUBLIEE)).thenReturn(Optional.of(annonce));

        assertThat(service.lire(id)).isSameAs(annonce);
    }

    @Test
    void lire_une_annonce_absente_ou_masquee_leve_introuvable() {
        UUID id = UUID.randomUUID();
        when(annonces.findByIdAndStatut(id, StatutAnnonce.PUBLIEE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.lire(id)).isInstanceOf(AnnonceIntrouvableException.class);
    }

    @Test
    void masquer_une_annonce_existante() {
        UUID id = UUID.randomUUID();
        Annonce annonce = annonceDe("nourchene");
        when(annonces.findById(id)).thenReturn(Optional.of(annonce));

        Annonce masquee = service.masquer(id, "Hors charte");

        assertThat(masquee.getStatut()).isEqualTo(StatutAnnonce.MASQUEE);
        assertThat(masquee.getMasqueeLe()).isEqualTo(MAINTENANT);
        assertThat(masquee.getMotifMasquage()).isEqualTo("Hors charte");
    }

    @Test
    void masquer_une_annonce_inexistante_leve_introuvable() {
        UUID id = UUID.randomUUID();
        when(annonces.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.masquer(id, null))
                .isInstanceOf(AnnonceIntrouvableException.class)
                .hasMessageContaining(id.toString());
    }

    private static Annonce annonceDe(String pseudo) {
        return Annonce.publier("BD Tales from the Crypt", "Édition 1972", Categorie.BD, TypeAnnonce.ECHANGE,
                "sub-1", pseudo, MAINTENANT);
    }
}
