package mg.working.harahara.repository;

import mg.working.harahara.entity.HistoriquePrixVente;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HistoriquePrixVenteRepository extends JpaRepository<HistoriquePrixVente, Long> {

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = "utilisateur")
    List<HistoriquePrixVente> findByArticleIdOrderByDateChangementDescIdDesc(Long articleId);
}
