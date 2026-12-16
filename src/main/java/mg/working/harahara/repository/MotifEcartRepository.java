package mg.working.harahara.repository;

import mg.working.harahara.entity.MotifEcart;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface MotifEcartRepository extends ReferentielRepository<MotifEcart> {

    /** Nombre de lignes d'ordre de fabrication et d'inventaire par motif. */
    @Query(value = """
            select motif_ecart_id, count(*)
            from (select motif_ecart_id from ligne_ordre_fabrication
                  union all
                  select motif_ecart_id from ligne_inventaire) l
            where motif_ecart_id is not null group by motif_ecart_id
            """, nativeQuery = true)
    List<Object[]> compterUtilisations();
}
