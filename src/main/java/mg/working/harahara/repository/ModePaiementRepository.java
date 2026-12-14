package mg.working.harahara.repository;

import mg.working.harahara.entity.ModePaiement;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ModePaiementRepository extends ReferentielRepository<ModePaiement> {

    /** Nombre de paiements par mode (annules compris : ils restent dans l'historique). */
    @Query(value = "select mode_paiement_id, count(*) from paiement group by mode_paiement_id", nativeQuery = true)
    List<Object[]> compterUtilisations();
}
