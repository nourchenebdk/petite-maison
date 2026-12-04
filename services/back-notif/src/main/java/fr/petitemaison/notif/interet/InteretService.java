package fr.petitemaison.notif.interet;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.petitemaison.notif.annonce.Categorie;

/** US3 : centres d'intérêt du membre connecté. */
@Service
public class InteretService {

    private static final Logger LOG = LoggerFactory.getLogger(InteretService.class);

    private final InteretRepository interets;

    public InteretService(InteretRepository interets) {
        this.interets = interets;
    }

    /** Catégories suivies par le membre, dans l'ordre de l'énumération. */
    @Transactional(readOnly = true)
    public List<Categorie> lister(String membreId) {
        return List.copyOf(ensemble(interets.findByMembreId(membreId).stream().map(Interet::getCategorie).toList()));
    }

    /**
     * Remplace l'ensemble des centres d'intérêt du membre (sémantique PUT).
     * Seules les différences sont écrites : catégories retirées supprimées, nouvelles ajoutées.
     * Une liste vide retire tous les centres d'intérêt.
     */
    @Transactional
    public List<Categorie> definir(String membreId, Collection<Categorie> categories) {
        Set<Categorie> voulues = ensemble(categories);
        List<Interet> actuels = interets.findByMembreId(membreId);
        Set<Categorie> deja = ensemble(actuels.stream().map(Interet::getCategorie).toList());

        interets.deleteAll(actuels.stream().filter(i -> !voulues.contains(i.getCategorie())).toList());
        interets.saveAll(voulues.stream().filter(c -> !deja.contains(c))
                .map(c -> Interet.de(membreId, c)).toList());

        LOG.info("Centres d'intérêt mis à jour categories={}", voulues);
        return List.copyOf(voulues);
    }

    /** Ensemble sans doublon, dans l'ordre de l'énumération. */
    private static Set<Categorie> ensemble(Collection<Categorie> categories) {
        Set<Categorie> resultat = EnumSet.noneOf(Categorie.class);
        resultat.addAll(categories);
        return resultat;
    }
}
