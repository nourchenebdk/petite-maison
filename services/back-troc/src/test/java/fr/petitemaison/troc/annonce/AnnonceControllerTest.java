package fr.petitemaison.troc.annonce;

import static fr.petitemaison.troc.Jetons.SUB_NOURCHENE;
import static fr.petitemaison.troc.Jetons.alice;
import static fr.petitemaison.troc.Jetons.emilie;
import static fr.petitemaison.troc.Jetons.nourchene;
import static fr.petitemaison.troc.Jetons.sansRole;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import fr.petitemaison.troc.annonce.dto.NouvelleAnnonce;
import fr.petitemaison.troc.securite.Auteur;
import fr.petitemaison.troc.securite.SecuriteConfig;

/**
 * Contrôleur testé avec la VRAIE configuration de sécurité (règles d'accès, réponses 401/403)
 * et le vrai gestionnaire d'erreurs ; seul le service est simulé.
 */
@WebMvcTest(AnnonceController.class)
@Import(SecuriteConfig.class)
@ActiveProfiles("test")
class AnnonceControllerTest {

    private static final UUID ID = UUID.fromString("0b9e4b1e-7d5c-4c1e-9a43-2f7f5b2f0001");
    private static final String ANNONCE_VALIDE = """
            {"titre":"Figurine Freddy 1984","description":"Boîte d'origine",
             "categorie":"FIGURINE","type":"ECHANGE"}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AnnonceService service;

    private static Annonce annonce() {
        Annonce annonce = Annonce.publier("Figurine Freddy 1984", "Boîte d'origine", Categorie.FIGURINE,
                TypeAnnonce.ECHANGE, SUB_NOURCHENE, "nourchene", Instant.parse("2026-12-04T10:00:00Z"));
        ReflectionTestUtils.setField(annonce, "id", ID);
        return annonce;
    }

    @Nested
    class Publier {

        @Test
        void un_membre_publie_une_annonce_201_avec_location_et_sans_identifiant_keycloak() throws Exception {
            when(service.publier(any(), any())).thenReturn(annonce());

            mvc.perform(post("/api/troc/annonces").with(nourchene())
                            .contentType(MediaType.APPLICATION_JSON).content(ANNONCE_VALIDE))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", endsWith("/api/troc/annonces/" + ID)))
                    .andExpect(jsonPath("$.id").value(ID.toString()))
                    .andExpect(jsonPath("$.statut").value("PUBLIEE"))
                    .andExpect(jsonPath("$.auteurPseudo").value("nourchene"))
                    .andExpect(jsonPath("$.auteurId").doesNotExist())
                    .andExpect(content().string(org.hamcrest.Matchers.not(containsString(SUB_NOURCHENE))));

            verify(service).publier(
                    eq(new NouvelleAnnonce("Figurine Freddy 1984", "Boîte d'origine",
                            Categorie.FIGURINE, TypeAnnonce.ECHANGE)),
                    eq(new Auteur(SUB_NOURCHENE, "nourchene")));
        }

        @Test
        void sans_jeton_401_au_format_problem_detail() throws Exception {
            mvc.perform(post("/api/troc/annonces")
                            .contentType(MediaType.APPLICATION_JSON).content(ANNONCE_VALIDE))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.title").value("Authentification requise"));

            verifyNoInteractions(service);
        }

        @Test
        void un_jeton_sans_role_membre_403() throws Exception {
            mvc.perform(post("/api/troc/annonces").with(sansRole())
                            .contentType(MediaType.APPLICATION_JSON).content(ANNONCE_VALIDE))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Accès refusé"));

            verifyNoInteractions(service);
        }

        @Test
        void champ_manquant_400_avec_le_detail_des_champs() throws Exception {
            mvc.perform(post("/api/troc/annonces").with(nourchene())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"description":"Sans titre ni type","categorie":"BD"}"""))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.erreurs.titre").value("le titre est obligatoire"))
                    .andExpect(jsonPath("$.erreurs.type").value("le type (ECHANGE ou DON) est obligatoire"))
                    .andExpect(jsonPath("$.trace").doesNotExist());

            verifyNoInteractions(service);
        }

        @Test
        void titre_trop_court_400() throws Exception {
            mvc.perform(post("/api/troc/annonces").with(nourchene())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"titre":"BD","description":"x","categorie":"BD","type":"DON"}"""))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.erreurs.titre").value("le titre doit contenir entre 3 et 100 caractères"));
        }

        @Test
        void categorie_inconnue_400_sans_message_technique() throws Exception {
            mvc.perform(post("/api/troc/annonces").with(nourchene())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"titre":"Vinyle","description":"x","categorie":"VINYLE","type":"DON"}"""))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("valeur inconnue")))
                    .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Jackson"))));
        }
    }

    @Nested
    class Lister {

        @Test
        void un_membre_liste_les_annonces_avec_les_valeurs_par_defaut() throws Exception {
            when(service.lister(null, 0, 20))
                    .thenReturn(new PageImpl<>(List.of(annonce()), PageRequest.of(0, 20), 1));

            mvc.perform(get("/api/troc/annonces").with(alice()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.contenu[0].titre").value("Figurine Freddy 1984"))
                    .andExpect(jsonPath("$.contenu[0].auteurPseudo").value("nourchene"))
                    .andExpect(jsonPath("$.contenu[0].auteurId").doesNotExist())
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.taille").value(20))
                    .andExpect(jsonPath("$.totalElements").value(1));
        }

        @Test
        void filtre_par_categorie_et_pagination() throws Exception {
            when(service.lister(Categorie.BD, 1, 100)).thenReturn(new PageImpl<>(List.of()));

            mvc.perform(get("/api/troc/annonces?categorie=BD&page=1&taille=100").with(alice()))
                    .andExpect(status().isOk());

            verify(service).lister(Categorie.BD, 1, 100);
        }

        @Test
        void page_negative_400() throws Exception {
            mvc.perform(get("/api/troc/annonces?page=-1").with(alice()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.erreurs.page").value("la page commence à 0"));
        }

        @Test
        void categorie_inconnue_en_parametre_400() throws Exception {
            mvc.perform(get("/api/troc/annonces?categorie=VINYLE").with(alice()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("categorie")));
        }

        @Test
        void sans_jeton_401() throws Exception {
            mvc.perform(get("/api/troc/annonces")).andExpect(status().isUnauthorized());
        }

        @Test
        void lire_une_annonce() throws Exception {
            when(service.lire(ID)).thenReturn(annonce());

            mvc.perform(get("/api/troc/annonces/" + ID).with(alice()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.description").value("Boîte d'origine"));
        }

        @Test
        void lire_une_annonce_introuvable_404() throws Exception {
            when(service.lire(ID)).thenThrow(new AnnonceIntrouvableException(ID));

            mvc.perform(get("/api/troc/annonces/" + ID).with(alice()))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Annonce introuvable"));
        }

        @Test
        void identifiant_illisible_400() throws Exception {
            mvc.perform(get("/api/troc/annonces/pas-un-uuid").with(alice()))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    class Masquer {

        @Test
        void un_moderateur_masque_une_annonce_avec_motif() throws Exception {
            Annonce masquee = annonce();
            masquee.masquer("Contrefaçon", Instant.parse("2026-12-04T11:00:00Z"));
            when(service.masquer(ID, "Contrefaçon")).thenReturn(masquee);

            mvc.perform(patch("/api/troc/annonces/" + ID + "/masquer").with(emilie())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"motif\":\"Contrefaçon\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.statut").value("MASQUEE"))
                    .andExpect(jsonPath("$.motifMasquage").value("Contrefaçon"));
        }

        @Test
        void le_motif_est_facultatif() throws Exception {
            Annonce masquee = annonce();
            masquee.masquer(null, Instant.parse("2026-12-04T11:00:00Z"));
            when(service.masquer(eq(ID), isNull())).thenReturn(masquee);

            mvc.perform(patch("/api/troc/annonces/" + ID + "/masquer").with(emilie()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.statut").value("MASQUEE"));
        }

        @Test
        void un_simple_membre_ne_peut_pas_masquer_403() throws Exception {
            mvc.perform(patch("/api/troc/annonces/" + ID + "/masquer").with(alice()))
                    .andExpect(status().isForbidden());

            verify(service, never()).masquer(any(), any());
        }

        @Test
        void masquer_une_annonce_inexistante_404() throws Exception {
            when(service.masquer(eq(ID), any())).thenThrow(new AnnonceIntrouvableException(ID));

            mvc.perform(patch("/api/troc/annonces/" + ID + "/masquer").with(emilie()))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    class RefusParDefaut {

        @Test
        void une_route_non_declaree_est_refusee_meme_authentifie() throws Exception {
            mvc.perform(delete("/api/troc/annonces/" + ID).with(emilie()))
                    .andExpect(status().isForbidden());
        }

        @Test
        void une_erreur_inattendue_renvoie_500_sans_detail_technique() throws Exception {
            when(service.lire(ID)).thenThrow(new IllegalStateException("connexion base perdue"));

            mvc.perform(get("/api/troc/annonces/" + ID).with(alice()))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.detail").value("Une erreur inattendue est survenue."))
                    .andExpect(content().string(org.hamcrest.Matchers.not(containsString("connexion base"))));
        }
    }

    /**
     * Entrées malformées du type de celles qu'envoie le scan actif OWASP ZAP : toujours un 4xx au
     * format ProblemDetail, sans détail technique, et sans appel au service. Jamais un 500.
     */
    @Nested
    class EntreesMalformees {

        @ParameterizedTest(name = "POST corps [{0}] -> 400")
        @ValueSource(strings = {
                "{\"titre\": ",                         // JSON tronqué
                " ",                                    // corps vide
                "[1,2]",                                // tableau au lieu d'un objet
                "\"Figurine\"",                         // chaîne au lieu d'un objet
                "{\"titre\":\"Figurine\",}",            // virgule finale
                "{\"titre\":\"Abc\",\"description\":\"x\",\"categorie\":\"BD\",\"type\":\"PRET\"}" // type inconnu
        })
        void corps_illisible_400(String corps) throws Exception {
            mvc.perform(post("/api/troc/annonces").with(nourchene())
                            .contentType(MediaType.APPLICATION_JSON).content(corps))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Requête invalide"))
                    .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Exception"))));

            verifyNoInteractions(service);
        }

        @ParameterizedTest(name = "GET /api/troc/annonces?{0} -> 400")
        @ValueSource(strings = {"page=abc", "page=1.5", "taille=0", "taille=-3", "taille=99999999999",
                "categorie=http%3A%2F%2Fwww.google.com%2F"})
        void parametre_invalide_400(String requete) throws Exception {
            mvc.perform(get("/api/troc/annonces?" + requete).with(alice()))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Requête invalide"));

            verifyNoInteractions(service);
        }

        @Test
        void masquer_identifiant_illisible_400() throws Exception {
            mvc.perform(patch("/api/troc/annonces/id/masquer").with(emilie())
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

            verifyNoInteractions(service);
        }

        @Test
        void masquer_corps_illisible_400() throws Exception {
            mvc.perform(patch("/api/troc/annonces/" + ID + "/masquer").with(emilie())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"motif\":"))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

            verifyNoInteractions(service);
        }

        @Test
        void type_de_contenu_non_json_415() throws Exception {
            mvc.perform(post("/api/troc/annonces").with(nourchene())
                            .contentType(MediaType.TEXT_PLAIN).content("titre=Figurine"))
                    .andExpect(status().isUnsupportedMediaType())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

            verifyNoInteractions(service);
        }
    }
}
