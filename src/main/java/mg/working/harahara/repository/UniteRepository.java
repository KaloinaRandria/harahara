package mg.working.harahara.repository;

import mg.working.harahara.entity.Unite;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface UniteRepository extends ReferentielRepository<Unite> {

    /**
     * Nombre d'utilisations par valeur : [id, nombre]. Une unite compte une fois par article
     * qui l'utilise comme unite de stock ou comme unite d'achat, par ligne de commande et par ligne de vente.
     */
    @Query(value = """
            select u.id, count(*) from (
                select unite_id as id from article
                union all select unite_achat_id from article where unite_achat_id is not null
                union all select unite_commande_id from ligne_commande_achat
                union all select unite_vente_id from ligne_vente
                union all select unite_id from historique_prix_vente
            ) u group by u.id
            """, nativeQuery = true)
    List<Object[]> compterUtilisations();
}
