package mg.working.harahara.repository;

import mg.working.harahara.entity.MotifEcart;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface MotifEcartRepository extends ReferentielRepository<MotifEcart> {

    /** Nombre de lignes d'ordre de fabrication par motif (les inventaires s'ajouteront avec leur module). */
    @Query(value = """
            select motif_ecart_id, count(*) from ligne_ordre_fabrication
            where motif_ecart_id is not null group by motif_ecart_id
            """, nativeQuery = true)
    List<Object[]> compterUtilisations();
}
