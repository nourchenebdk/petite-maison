package fr.petitemaison.troc.annonce;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Annonce de troc. Les règles métier (publication, masquage) sont portées par l'entité.
 * L'identifiant Keycloak de l'auteur est conservé pour la traçabilité mais n'est jamais exposé.
 */
@Entity
@Table(name = "annonce")
public class Annonce {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 100)
    private String titre;

    @Column(nullable = false, length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Categorie categorie;

    @Enumerated(EnumType.STRING)
    @Column(name = "type_annonce", nullable = false, length = 10)
    private TypeAnnonce type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private StatutAnnonce statut;

    /**
     * Claim "sub" du jeton Keycloak : jamais renvoyé par l'API, transmis seulement à back-notif
     * dans l'événement AnnoncePubliee (critère US4 « sauf l'auteur »).
     */
    @Column(name = "auteur_id", nullable = false, length = 64)
    private String auteurId;

    /** Claim "preferred_username" : seule identité de l'auteur visible des autres membres. */
    @Column(name = "auteur_pseudo", nullable = false, length = 100)
    private String auteurPseudo;

    @Column(name = "publiee_le", nullable = false)
    private Instant publieeLe;

    @Column(name = "masquee_le")
    private Instant masqueeLe;

    @Column(name = "motif_masquage", length = 500)
    private String motifMasquage;

    /** Réservé à JPA. */
    protected Annonce() {
    }

    private Annonce(String titre, String description, Categorie categorie, TypeAnnonce type,
                    String auteurId, String auteurPseudo, Instant publieeLe) {
        this.titre = Objects.requireNonNull(titre, "titre");
        this.description = Objects.requireNonNull(description, "description");
        this.categorie = Objects.requireNonNull(categorie, "categorie");
        this.type = Objects.requireNonNull(type, "type");
        this.auteurId = Objects.requireNonNull(auteurId, "auteurId");
        this.auteurPseudo = Objects.requireNonNull(auteurPseudo, "auteurPseudo");
        this.publieeLe = Objects.requireNonNull(publieeLe, "publieeLe");
        this.statut = StatutAnnonce.PUBLIEE;
    }

    /** US1 : une nouvelle annonce est immédiatement visible des membres. */
    public static Annonce publier(String titre, String description, Categorie categorie, TypeAnnonce type,
                                  String auteurId, String auteurPseudo, Instant maintenant) {
        return new Annonce(titre, description, categorie, type, auteurId, auteurPseudo, maintenant);
    }

    /**
     * US5 : masque l'annonce. Masquer une annonce déjà masquée ne change rien
     * (idempotent : la date et le motif d'origine sont conservés).
     */
    public void masquer(String motif, Instant maintenant) {
        if (statut == StatutAnnonce.MASQUEE) {
            return;
        }
        this.statut = StatutAnnonce.MASQUEE;
        this.masqueeLe = Objects.requireNonNull(maintenant, "maintenant");
        this.motifMasquage = motif;
    }

    public boolean estPubliee() {
        return statut == StatutAnnonce.PUBLIEE;
    }

    public UUID getId() {
        return id;
    }

    public String getTitre() {
        return titre;
    }

    public String getDescription() {
        return description;
    }

    public Categorie getCategorie() {
        return categorie;
    }

    public TypeAnnonce getType() {
        return type;
    }

    public StatutAnnonce getStatut() {
        return statut;
    }

    public String getAuteurId() {
        return auteurId;
    }

    public String getAuteurPseudo() {
        return auteurPseudo;
    }

    public Instant getPublieeLe() {
        return publieeLe;
    }

    public Instant getMasqueeLe() {
        return masqueeLe;
    }

    public String getMotifMasquage() {
        return motifMasquage;
    }
}
