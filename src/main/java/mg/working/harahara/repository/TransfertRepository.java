package mg.working.harahara.repository;

import mg.working.harahara.entity.Transfert;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;

public interface TransfertRepository extends JpaRepository<Transfert, Long> {

    @Query("""
            select distinct t from Transfert t
            join fetch t.source
            join fetch t.destination
            join fetch t.saisiPar
            left join fetch t.lignes l
            left join fetch l.article
            where t.id = :id
            """)
    Optional<Transfert> findAvecDetails(@Param("id") Long id);

    /** Recherche sur le numero, sur une periode ; entrepotId null = tous (source ou destination). */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"source", "destination", "saisiPar"})
    @Query("""
            select t from Transfert t
            where lower(t.numero) like lower(concat('%', :texte, '%'))
              and t.dateTransfert between :du and :au
              and (:entrepotId is null or t.source.id = :entrepotId or t.destination.id = :entrepotId)
            """)
    Page<Transfert> rechercher(@Param("texte") String texte, @Param("entrepotId") Long entrepotId,
                               @Param("du") LocalDate du, @Param("au") LocalDate au, Pageable pageable);
}
