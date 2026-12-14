package mg.working.harahara.repository;

import mg.working.harahara.entity.Avoir;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AvoirRepository extends JpaRepository<Avoir, Long> {

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD,
            attributePaths = {"saisiPar", "lignes", "lignes.ligneVente", "lignes.ligneVente.article"})
    List<Avoir> findByVenteIdOrderByIdAsc(Long venteId);

    /** Detail d'un avoir : facture, client, auteur, lignes et articles. */
    @Query("""
            select distinct a from Avoir a
            join fetch a.vente v
            join fetch v.client
            join fetch a.saisiPar
            left join fetch a.lignes la
            left join fetch la.ligneVente lv
            left join fetch lv.article
            where a.id = :id
            """)
    Optional<Avoir> findAvecDetails(@Param("id") Long id);
}
