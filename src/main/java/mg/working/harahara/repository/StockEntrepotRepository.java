package mg.working.harahara.repository;

import mg.working.harahara.entity.StockEntrepot;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StockEntrepotRepository extends JpaRepository<StockEntrepot, Long> {

    /** A lire APRES le verrou du stock global de l'article (StockRepository.findPourMiseAJour). */
    Optional<StockEntrepot> findByArticleIdAndEntrepotId(Long articleId, Long entrepotId);

    /** Repartition de plusieurs articles, entrepot principal en premier. */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = "entrepot")
    @Query("""
            select se from StockEntrepot se
            where se.article.id in :articleIds
            order by se.entrepot.principal desc, se.entrepot.nom
            """)
    List<StockEntrepot> repartition(@Param("articleIds") Collection<Long> articleIds);

    /** Articles deja passes par l'entrepot (quantite 0 comprise). */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"entrepot", "article"})
    List<StockEntrepot> findByEntrepotId(Long entrepotId);

    /** [id entrepot, id article, quantite] : valeurs seules, rien n'est garde en memoire avant les verrous. */
    @Query("""
            select se.entrepot.id, se.article.id, se.quantite from StockEntrepot se
            where se.article.id in :articleIds and se.quantite > 0
            """)
    List<Object[]> quantites(@Param("articleIds") Collection<Long> articleIds);

    /** [id entrepot, nombre d'articles en stock, valeur au CMUP]. */
    @Query("""
            select se.entrepot.id, count(se), sum(se.quantite * s.cmup)
            from StockEntrepot se join Stock s on s.article = se.article
            where se.quantite > 0 group by se.entrepot.id
            """)
    List<Object[]> syntheseParEntrepot();

    @Query("""
            select coalesce(sum(se.quantite * s.cmup), 0)
            from StockEntrepot se join Stock s on s.article = se.article
            where se.entrepot.id = :entrepotId
            """)
    BigDecimal valeurEntrepot(@Param("entrepotId") Long entrepotId);

    @Query("select count(se) > 0 from StockEntrepot se where se.entrepot.id = :entrepotId and se.quantite > 0")
    boolean contientDuStock(@Param("entrepotId") Long entrepotId);
}
