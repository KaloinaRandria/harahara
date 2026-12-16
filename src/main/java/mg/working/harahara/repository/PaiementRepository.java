package mg.working.harahara.repository;

import mg.working.harahara.entity.Paiement;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PaiementRepository extends JpaRepository<Paiement, Long> {

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"saisiPar", "annulePar"})
    List<Paiement> findByVenteIdOrderByIdAsc(Long venteId);

    /** Facture du paiement, sans charger celui-ci : il doit etre lu apres le verrou de la facture. */
    @Query("select p.vente.id from Paiement p where p.id = :id")
    Optional<Long> findVenteId(@Param("id") Long id);
}
