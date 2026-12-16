package mg.working.harahara.repository;

import mg.working.harahara.entity.MouvementStock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MouvementStockRepository extends JpaRepository<MouvementStock, Long> {

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD,
            attributePaths = {"utilisateur", "vente", "reception", "ordreFabrication", "transfert", "inventaire"})
    Page<MouvementStock> findByArticleId(Long articleId, Pageable pageable);

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD,
            attributePaths = {"utilisateur", "vente", "reception", "ordreFabrication", "transfert", "inventaire"})
    Page<MouvementStock> findByArticleIdAndEntrepotId(Long articleId, Long entrepotId, Pageable pageable);
}
