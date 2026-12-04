package fr.petitemaison.notif.interet;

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

/** Centre d'intérêt d'un membre (US3) : il veut être notifié des annonces de cette catégorie. */
@Entity
@Table(name = "interet")
public class Interet {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Claim "sub" Keycloak du membre (identifiant opaque, jamais exposé par l'API). */
    @Column(name = "membre_id", nullable = false, length = 64)
    private String membreId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Categorie categorie;

    /** Réservé à JPA. */
    protected Interet() {
    }

    private Interet(String membreId, Categorie categorie) {
        this.membreId = Objects.requireNonNull(membreId, "membreId");
        this.categorie = Objects.requireNonNull(categorie, "categorie");
    }

    public static Interet de(String membreId, Categorie categorie) {
        return new Interet(membreId, categorie);
    }

    public UUID getId() {
        return id;
    }

    public String getMembreId() {
        return membreId;
    }

    public Categorie getCategorie() {
        return categorie;
    }
}
