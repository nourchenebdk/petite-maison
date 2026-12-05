package fr.petitemaison.notif;

import static fr.petitemaison.notif.Jetons.SUB_ALICE;
import static fr.petitemaison.notif.Jetons.alice;
import static fr.petitemaison.notif.Jetons.sansRole;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

import fr.petitemaison.notif.annonce.Categorie;
import fr.petitemaison.notif.annonce.TypeAnnonce;
import fr.petitemaison.notif.interet.InteretController;
import fr.petitemaison.notif.interet.InteretService;
import fr.petitemaison.notif.notification.Notification;
import fr.petitemaison.notif.notification.NotificationController;
import fr.petitemaison.notif.notification.NotificationIntrouvableException;
import fr.petitemaison.notif.notification.NotificationService;
import fr.petitemaison.notif.securite.SecuriteConfig;

/**
 * Contrôleurs US3 et US4 testés avec la VRAIE configuration de sécurité et le vrai
 * gestionnaire d'erreurs ; seuls les services sont simulés.
 */
@WebMvcTest({InteretController.class, NotificationController.class})
@Import(SecuriteConfig.class)
@ActiveProfiles("test")
class ApiNotificationsControllerTest {

    private static final UUID ID = UUID.fromString("7c1e2d3f-0000-4000-8000-00000000a001");
    private static final UUID ANNONCE = UUID.fromString("0b9e4b1e-7d5c-4c1e-9a43-2f7f5b2f0001");

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private InteretService interets;
    @MockitoBean
    private NotificationService notifications;

    private static Notification notification() {
        Notification notification = Notification.creer(SUB_ALICE, ANNONCE, "Figurine Pinhead",
                Categorie.FIGURINE, TypeAnnonce.ECHANGE, Instant.parse("2026-12-04T10:00:00Z"));
        ReflectionTestUtils.setField(notification, "id", ID);
        return notification;
    }

    @Nested
    class CentresInteret {

        @Test
        void un_membre_lit_ses_centres_d_interet() throws Exception {
            when(interets.lister(SUB_ALICE)).thenReturn(List.of(Categorie.FIGURINE));

            mvc.perform(get("/api/notifications/interets").with(alice()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.categories[0]").value("FIGURINE"));
        }

        @Test
        void un_membre_definit_ses_centres_d_interet_pour_son_propre_compte() throws Exception {
            when(interets.definir(SUB_ALICE, List.of(Categorie.FIGURINE, Categorie.BD)))
                    .thenReturn(List.of(Categorie.FIGURINE, Categorie.BD));

            mvc.perform(put("/api/notifications/interets").with(alice())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"categories\":[\"FIGURINE\",\"BD\"]}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.categories.length()").value(2));

            verify(interets).definir(SUB_ALICE, List.of(Categorie.FIGURINE, Categorie.BD));
        }

        @Test
        void liste_absente_400() throws Exception {
            mvc.perform(put("/api/notifications/interets").with(alice())
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.erreurs.categories").exists());

            verifyNoInteractions(interets);
        }

        @Test
        void categorie_inconnue_400_sans_message_technique() throws Exception {
            mvc.perform(put("/api/notifications/interets").with(alice())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"categories\":[\"VINYLE\"]}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("catégorie inconnue")))
                    .andExpect(content().string(not(containsString("Jackson"))));
        }

        @Test
        void sans_jeton_401_au_format_problem_detail() throws Exception {
            mvc.perform(get("/api/notifications/interets"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Authentification requise"));
        }

        @Test
        void un_jeton_sans_role_membre_403() throws Exception {
            mvc.perform(put("/api/notifications/interets").with(sansRole())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"categories\":[]}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.title").value("Accès refusé"));

            verifyNoInteractions(interets);
        }
    }

    @Nested
    class Notifications {

        @Test
        void un_membre_liste_ses_notifications_sans_identifiant_de_membre() throws Exception {
            when(notifications.lister(SUB_ALICE, 0, 20))
                    .thenReturn(new PageImpl<>(List.of(notification()), PageRequest.of(0, 20), 1));

            mvc.perform(get("/api/notifications").with(alice()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.contenu[0].id").value(ID.toString()))
                    .andExpect(jsonPath("$.contenu[0].annonceId").value(ANNONCE.toString()))
                    .andExpect(jsonPath("$.contenu[0].titre").value("Figurine Pinhead"))
                    .andExpect(jsonPath("$.contenu[0].lue").value(false))
                    .andExpect(jsonPath("$.contenu[0].membreId").doesNotExist())
                    .andExpect(content().string(not(containsString(SUB_ALICE))))
                    .andExpect(jsonPath("$.totalElements").value(1));
        }

        @Test
        void taille_nulle_400() throws Exception {
            mvc.perform(get("/api/notifications?taille=0").with(alice()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.erreurs.taille").value("la taille minimale est 1"));
        }

        @Test
        void marquer_lue_sa_notification() throws Exception {
            Notification lue = notification();
            lue.marquerLue(Instant.parse("2026-12-04T11:00:00Z"));
            when(notifications.marquerLue(ID, SUB_ALICE)).thenReturn(lue);

            mvc.perform(patch("/api/notifications/" + ID + "/lue").with(alice()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.lue").value(true))
                    .andExpect(jsonPath("$.lueLe").value("2026-12-04T11:00:00Z"));
        }

        @Test
        void marquer_lue_la_notification_d_un_autre_404() throws Exception {
            when(notifications.marquerLue(ID, SUB_ALICE)).thenThrow(new NotificationIntrouvableException(ID));

            mvc.perform(patch("/api/notifications/" + ID + "/lue").with(alice()))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Notification introuvable"));
        }

        @Test
        void identifiant_illisible_400() throws Exception {
            mvc.perform(patch("/api/notifications/pas-un-uuid/lue").with(alice()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("id")));
        }

        @Test
        void sans_jeton_401() throws Exception {
            mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
            verifyNoInteractions(notifications);
        }
    }

    @Nested
    class RefusParDefaut {

        @Test
        void une_route_non_declaree_est_refusee_meme_authentifie() throws Exception {
            mvc.perform(delete("/api/notifications/" + ID).with(alice()))
                    .andExpect(status().isForbidden());
        }

        @Test
        void une_erreur_inattendue_renvoie_500_sans_detail_technique() throws Exception {
            when(notifications.lister(any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
                    .thenThrow(new IllegalStateException("connexion base perdue"));

            mvc.perform(get("/api/notifications").with(alice()))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.detail").value("Une erreur inattendue est survenue."))
                    .andExpect(content().string(not(containsString("connexion base"))));
        }

        @Test
        void pas_d_appel_au_service_quand_l_acces_est_refuse() throws Exception {
            mvc.perform(put("/api/notifications/interets").with(sansRole())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"categories\":[\"BD\"]}"));

            verify(interets, org.mockito.Mockito.never()).definir(any(), anyList());
        }
    }

    /**
     * Entrées malformées du type de celles qu'envoie le scan actif OWASP ZAP : toujours un 4xx au
     * format ProblemDetail, sans détail technique, et sans appel au service. Jamais un 500.
     */
    @Nested
    class EntreesMalformees {

        @ParameterizedTest(name = "PUT intérêts corps [{0}] -> 400")
        @ValueSource(strings = {
                "{\"categories\": [}",                  // JSON tronqué
                " ",                                    // corps vide
                "[\"BD\"]",                             // tableau au lieu d'un objet
                "{\"categories\":\"BD\"}",              // chaîne au lieu d'une liste
                "{\"categories\":[null]}",              // élément nul
                "{\"categories\":null}"                 // liste nulle
        })
        void corps_illisible_400(String corps) throws Exception {
            mvc.perform(put("/api/notifications/interets").with(alice())
                            .contentType(MediaType.APPLICATION_JSON).content(corps))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Requête invalide"))
                    .andExpect(content().string(not(containsString("Exception"))));

            verifyNoInteractions(interets);
        }

        @ParameterizedTest(name = "GET /api/notifications?{0} -> 400")
        @ValueSource(strings = {"page=abc", "page=-1", "page=1.5", "taille=-5", "taille=99999999999",
                "page=http%3A%2F%2Fwww.google.com%2F"})
        void parametre_invalide_400(String requete) throws Exception {
            mvc.perform(get("/api/notifications?" + requete).with(alice()))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Requête invalide"));

            verifyNoInteractions(notifications);
        }

        @ParameterizedTest(name = "PATCH /api/notifications/{0}/lue -> 400")
        @ValueSource(strings = {"id", "123", "7c1e2d3f-0000-4000-8000"})
        void identifiant_illisible_400(String id) throws Exception {
            mvc.perform(patch("/api/notifications/" + id + "/lue").with(alice()))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

            verifyNoInteractions(notifications);
        }

        @Test
        void type_de_contenu_non_json_415() throws Exception {
            mvc.perform(put("/api/notifications/interets").with(alice())
                            .contentType(MediaType.TEXT_PLAIN).content("BD"))
                    .andExpect(status().isUnsupportedMediaType())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

            verifyNoInteractions(interets);
        }
    }
}
