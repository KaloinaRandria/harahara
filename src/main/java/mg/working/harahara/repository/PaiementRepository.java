package mg.working.harahara.repository;

import mg.working.harahara.entity.Paiement;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PaiementRepository extends JpaRepository<Paiement, Long> {

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"saisiPar", "annulePar"})
    List<Paiement> findByVenteIdOrderByIdAsc(Long venteId);
}
