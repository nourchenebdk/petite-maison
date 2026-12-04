package fr.petitemaison.notif.interet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import fr.petitemaison.notif.annonce.Categorie;

@ExtendWith(MockitoExtension.class)
class InteretServiceTest {

    private static final String ALICE = "sub-alice";

    @Mock
    private InteretRepository interets;

    @SuppressWarnings("unchecked")
    private final ArgumentCaptor<List<Interet>> captureur = ArgumentCaptor.forClass(List.class);

    @Test
    void lister_renvoie_les_categories_dans_l_ordre_de_l_enumeration() {
        when(interets.findByMembreId(ALICE)).thenReturn(List.of(
                Interet.de(ALICE, Categorie.LIVRE), Interet.de(ALICE, Categorie.FIGURINE)));

        assertThat(new InteretService(interets).lister(ALICE))
                .containsExactly(Categorie.FIGURINE, Categorie.LIVRE);
    }

    @Test
    void definir_ecrit_seulement_les_differences() {
        Interet bd = Interet.de(ALICE, Categorie.BD);
        Interet figurine = Interet.de(ALICE, Categorie.FIGURINE);
        when(interets.findByMembreId(ALICE)).thenReturn(List.of(bd, figurine));

        List<Categorie> resultat = new InteretService(interets)
                .definir(ALICE, List.of(Categorie.LIVRE, Categorie.FIGURINE, Categorie.LIVRE));

        assertThat(resultat).containsExactly(Categorie.FIGURINE, Categorie.LIVRE);   // doublon ignoré
        verify(interets).deleteAll(captureur.capture());
        assertThat(captureur.getValue()).containsExactly(bd);                      // BD retirée
        verify(interets).saveAll(captureur.capture());
        assertThat(captureur.getValue()).singleElement().satisfies(i -> {         // LIVRE ajoutée
            assertThat(i.getMembreId()).isEqualTo(ALICE);
            assertThat(i.getCategorie()).isEqualTo(Categorie.LIVRE);
        });
    }

    @Test
    void definir_une_liste_vide_retire_tout() {
        Interet bd = Interet.de(ALICE, Categorie.BD);
        when(interets.findByMembreId(ALICE)).thenReturn(List.of(bd));

        assertThat(new InteretService(interets).definir(ALICE, List.of())).isEmpty();

        verify(interets).deleteAll(captureur.capture());
        assertThat(captureur.getValue()).containsExactly(bd);
        verify(interets).saveAll(captureur.capture());
        assertThat(captureur.getValue()).isEmpty();
    }
}
