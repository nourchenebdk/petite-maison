package fr.petitemaison.notif.interet;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import fr.petitemaison.notif.annonce.Categorie;

public interface InteretRepository extends JpaRepository<Interet, UUID> {

    List<Interet> findByMembreId(String membreId);

    /** US4 : identifiants des membres intéressés par une catégorie. */
    @Query("select distinct i.membreId from Interet i where i.categorie = :categorie")
    List<String> membresInteresses(@Param("categorie") Categorie categorie);
}
