package mg.working.harahara.repository;

import mg.working.harahara.entity.Nomenclature;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface NomenclatureRepository extends JpaRepository<Nomenclature, Long> {

    /** Detail complet : produit, dernier auteur, lignes et matieres. */
    @Query("""
            select distinct n from Nomenclature n
            join fetch n.article
            join fetch n.modifiePar
            left join fetch n.lignes l
            left join fetch l.article
            where n.id = :id
            """)
    Optional<Nomenclature> findAvecDetails(@Param("id") Long id);

    @Query("""
            select distinct n from Nomenclature n
            join fetch n.article
            left join fetch n.lignes l
            left join fetch l.article
            where n.article.id = :articleId
            """)
    Optional<Nomenclature> findParArticle(@Param("articleId") Long articleId);

    /** Toutes les recettes avec leurs matieres, par designation de produit. */
    @Query("""
            select distinct n from Nomenclature n
            join fetch n.article a
            left join fetch n.lignes l
            left join fetch l.article
            order by a.designation
            """)
    List<Nomenclature> listerAvecDetails();

    @Query("select n.id from Nomenclature n where n.article.id = :articleId")
    Optional<Long> findIdParArticle(@Param("articleId") Long articleId);

    /** L'article figure dans une recette ou un ordre, comme produit ou comme matiere. */
    @Query(value = """
            select exists (select 1 from nomenclature where article_id = :articleId)
                or exists (select 1 from ligne_nomenclature where article_id = :articleId)
                or exists (select 1 from ordre_fabrication where article_id = :articleId)
                or exists (select 1 from ligne_ordre_fabrication where article_id = :articleId)
            """, nativeQuery = true)
    boolean utiliseArticle(@Param("articleId") Long articleId);
}
