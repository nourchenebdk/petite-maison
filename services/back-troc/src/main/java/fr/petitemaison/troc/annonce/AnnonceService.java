package fr.petitemaison.troc.annonce;

import java.time.Clock;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.petitemaison.troc.annonce.dto.NouvelleAnnonce;
import fr.petitemaison.troc.evenement.AnnoncePubliee;
import fr.petitemaison.troc.securite.Auteur;

/** Cas d'usage du troc : publier (US1), lister / lire (US2), masquer (US5). */
@Service
public class AnnonceService {

    /** US2 : taille de page maximale, quelle que soit la demande du client. */
    public static final int TAILLE_MAX = 50;

    private static final Logger LOG = LoggerFactory.getLogger(AnnonceService.class);
    private static final Sort PLUS_RECENTES_D_ABORD =
            Sort.by(Sort.Order.desc("publieeLe"), Sort.Order.desc("id"));

    private final AnnonceRepository annonces;
    private final ApplicationEventPublisher evenements;
    private final Clock horloge;

    public AnnonceService(AnnonceRepository annonces, ApplicationEventPublisher evenements, Clock horloge) {
        this.annonces = annonces;
        this.evenements = evenements;
        this.horloge = horloge;
    }

    /**
     * Enregistre l'annonce et émet l'événement applicatif AnnoncePubliee.
     * L'envoi Kafka n'a lieu qu'après le commit (cf. PublicateurEvenements).
     */
    @Transactional
    public Annonce publier(NouvelleAnnonce demande, Auteur auteur) {
        Annonce annonce = annonces.save(Annonce.publier(
                demande.titre(), demande.description(), demande.categorie(), demande.type(),
                auteur.id(), auteur.pseudo(), horloge.instant()));
        evenements.publishEvent(AnnoncePubliee.de(annonce));
        LOG.info("Annonce publiée id={} categorie={}", annonce.getId(), annonce.getCategorie());
        return annonce;
    }

    /** Annonces publiées uniquement, la plus récente d'abord ; catégorie facultative. */
    @Transactional(readOnly = true)
    public Page<Annonce> lister(Categorie categorie, int page, int taille) {
        PageRequest demande = PageRequest.of(page, Math.min(taille, TAILLE_MAX), PLUS_RECENTES_D_ABORD);
        return categorie == null
                ? annonces.findByStatut(StatutAnnonce.PUBLIEE, demande)
                : annonces.findByStatutAndCategorie(StatutAnnonce.PUBLIEE, categorie, demande);
    }

    /** Une annonce masquée est introuvable pour tous (404), y compris pour un modérateur (KISS). */
    @Transactional(readOnly = true)
    public Annonce lire(UUID id) {
        return annonces.findByIdAndStatut(id, StatutAnnonce.PUBLIEE)
                .orElseThrow(() -> new AnnonceIntrouvableException(id));
    }

    @Transactional
    public Annonce masquer(UUID id, String motif) {
        Annonce annonce = annonces.findById(id).orElseThrow(() -> new AnnonceIntrouvableException(id));
        annonce.masquer(motif, horloge.instant());
        LOG.info("Annonce masquée id={}", id);
        return annonce;
    }
}
