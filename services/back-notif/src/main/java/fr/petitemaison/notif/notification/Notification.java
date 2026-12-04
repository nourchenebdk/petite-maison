package fr.petitemaison.notif.notification;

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

import fr.petitemaison.notif.annonce.Categorie;
import fr.petitemaison.notif.annonce.TypeAnnonce;

/**
 * Notification d'une nouvelle annonce à un membre intéressé (US4).
 * Unicité (membre, annonce) en base : rejouer un événement Kafka ne crée pas de doublon.
 * Limite connue : si l'annonce est masquée ensuite, le titre reste visible ici (cf. CLAUDE.md).
 */
@Entity
@Table(name = "notification")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Claim "sub" Keycloak du destinataire (identifiant opaque, jamais exposé par l'API). */
    @Column(name = "membre_id", nullable = false, length = 64)
    private String membreId;

    @Column(name = "annonce_id", nullable = false)
    private UUID annonceId;

    @Column(nullable = false, length = 100)
    private String titre;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Categorie categorie;

    @Enumerated(EnumType.STRING)
    @Column(name = "type_annonce", nullable = false, length = 10)
    private TypeAnnonce type;

    @Column(name = "creee_le", nullable = false)
    private Instant creeeLe;

    @Column(name = "lue_le")
    private Instant lueLe;

    /** Réservé à JPA. */
    protected Notification() {
    }

    private Notification(String membreId, UUID annonceId, String titre, Categorie categorie,
                         TypeAnnonce type, Instant creeeLe) {
        this.membreId = Objects.requireNonNull(membreId, "membreId");
        this.annonceId = Objects.requireNonNull(annonceId, "annonceId");
        this.titre = Objects.requireNonNull(titre, "titre");
        this.categorie = Objects.requireNonNull(categorie, "categorie");
        this.type = Objects.requireNonNull(type, "type");
        this.creeeLe = Objects.requireNonNull(creeeLe, "creeeLe");
    }

    public static Notification creer(String membreId, UUID annonceId, String titre, Categorie categorie,
                                     TypeAnnonce type, Instant maintenant) {
        return new Notification(membreId, annonceId, titre, categorie, type, maintenant);
    }

    /** Marquer comme lue est idempotent : la date de première lecture est conservée. */
    public void marquerLue(Instant maintenant) {
        if (lueLe == null) {
            lueLe = Objects.requireNonNull(maintenant, "maintenant");
        }
    }

    public boolean estLue() {
        return lueLe != null;
    }

    public UUID getId() {
        return id;
    }

    public String getMembreId() {
        return membreId;
    }

    public UUID getAnnonceId() {
        return annonceId;
    }

    public String getTitre() {
        return titre;
    }

    public Categorie getCategorie() {
        return categorie;
    }

    public TypeAnnonce getType() {
        return type;
    }

    public Instant getCreeeLe() {
        return creeeLe;
    }

    public Instant getLueLe() {
        return lueLe;
    }
}
