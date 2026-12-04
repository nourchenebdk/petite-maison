package fr.petitemaison.notif.notification;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    Page<Notification> findByMembreId(String membreId, Pageable pageable);

    /** Une notification n'est trouvée que par son destinataire. */
    Optional<Notification> findByIdAndMembreId(UUID id, String membreId);

    boolean existsByMembreIdAndAnnonceId(String membreId, UUID annonceId);
}
