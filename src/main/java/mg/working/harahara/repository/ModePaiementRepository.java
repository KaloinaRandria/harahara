package mg.working.harahara.repository;

import mg.working.harahara.entity.ModePaiement;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ModePaiementRepository extends ReferentielRepository<ModePaiement> {

    /** Nombre de paiements, remboursements et paiements fournisseur par mode (annules compris : ils restent dans l'historique). */
    @Query(value = """
            select mode_paiement_id, count(*)
            from (select mode_paiement_id from paiement
                  union all
                  select mode_paiement_id from remboursement
                  union all
                  select mode_paiement_id from paiement_fournisseur) u
            group by mode_paiement_id
            """, nativeQuery = true)
    List<Object[]> compterUtilisations();
}
