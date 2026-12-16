package mg.working.harahara.repository;

import mg.working.harahara.entity.Remboursement;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RemboursementRepository extends JpaRepository<Remboursement, Long> {

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"saisiPar", "annulePar"})
    List<Remboursement> findByVenteIdOrderByIdAsc(Long venteId);

    /** Facture du remboursement, sans charger celui-ci : il doit etre lu apres le verrou de la facture. */
    @Query("select r.vente.id from Remboursement r where r.id = :id")
    Optional<Long> findVenteId(@Param("id") Long id);
}
