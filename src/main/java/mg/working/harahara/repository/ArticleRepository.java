package mg.working.harahara.repository;

import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.TypeArticle;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ArticleRepository extends JpaRepository<Article, Long> {

    Optional<Article> findByReferenceIgnoreCase(String reference);

    /**
     * Recherche sur la reference ou la designation ; texte vide = tout.
     * type null = tous les types, actif null = actifs et inactifs.
     */
    @Query("""
            select a from Article a
            where (:type is null or a.type = :type)
              and (:actif is null or a.actif = :actif)
              and (lower(a.reference) like lower(concat('%', :texte, '%'))
                   or lower(a.designation) like lower(concat('%', :texte, '%')))
            """)
    Page<Article> rechercher(@Param("texte") String texte, @Param("type") TypeArticle type,
                             @Param("actif") Boolean actif, Pageable pageable);

    /** Articles actifs des types donnes (ex. les articles achetables pour les commandes). */
    List<Article> findByActifTrueAndTypeInOrderByDesignationAsc(Collection<TypeArticle> types);
}
