package mg.working.harahara.repository;

import mg.working.harahara.entity.PaiementFournisseur;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PaiementFournisseurRepository extends JpaRepository<PaiementFournisseur, Long> {

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"saisiPar", "annulePar"})
    List<PaiementFournisseur> findByCommandeIdOrderByIdAsc(Long commandeId);

    /** Commande du paiement, sans charger celui-ci : il doit etre lu apres le verrou de la commande. */
    @Query("select p.commande.id from PaiementFournisseur p where p.id = :id")
    Optional<Long> findCommandeId(@Param("id") Long id);
}
