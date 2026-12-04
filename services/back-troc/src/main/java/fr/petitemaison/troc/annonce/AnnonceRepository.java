package fr.petitemaison.troc.annonce;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AnnonceRepository extends JpaRepository<Annonce, UUID> {

    Page<Annonce> findByStatut(StatutAnnonce statut, Pageable pageable);

    Page<Annonce> findByStatutAndCategorie(StatutAnnonce statut, Categorie categorie, Pageable pageable);

    Optional<Annonce> findByIdAndStatut(UUID id, StatutAnnonce statut);
}
