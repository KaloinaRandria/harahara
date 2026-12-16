package mg.working.harahara.repository;

import jakarta.persistence.LockModeType;
import mg.working.harahara.entity.Inventaire;
import mg.working.harahara.entity.StatutInventaire;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface InventaireRepository extends JpaRepository<Inventaire, Long> {

    /** Statuts pendant lesquels les articles sont geles. */
    Set<StatutInventaire> OUVERTS = EnumSet.copyOf(
            Arrays.stream(StatutInventaire.values()).filter(StatutInventaire::estOuvert).toList());

    /** Detail complet : entrepot, utilisateurs, lignes et articles. */
    @Query("""
            select distinct i from Inventaire i
            join fetch i.entrepot
            join fetch i.creePar
            left join fetch i.comptePar
            left join fetch i.rejetePar
            left join fetch i.validePar
            left join fetch i.annulePar
            left join fetch i.lignes l
            left join fetch l.article
            where i.id = :id
            """)
    Optional<Inventaire> findAvecDetails(@Param("id") Long id);

    /** Recherche sur le numero ; statut et entrepot null = tous. */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"entrepot", "creePar", "validePar"})
    @Query("""
            select i from Inventaire i
            where lower(i.numero) like lower(concat('%', :texte, '%'))
              and (:statut is null or i.statut = :statut)
              and (:entrepotId is null or i.entrepot.id = :entrepotId)
            """)
    Page<Inventaire> rechercher(@Param("texte") String texte, @Param("statut") StatutInventaire statut,
                                @Param("entrepotId") Long entrepotId, Pageable pageable);

    /** Verrou de l'inventaire (SELECT ... FOR UPDATE), a prendre avant de lire son statut pour le changer. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Inventaire i where i.id = :id")
    Optional<Inventaire> findPourMiseAJour(@Param("id") Long id);

    long countByStatut(StatutInventaire statut);

    boolean existsByEntrepotIdAndStatutIn(Long entrepotId, Collection<StatutInventaire> statuts);

    /** Inventaires ouverts qui contiennent l'article dans cet entrepot : tant qu'il y en a un, il y est gele. */
    @Query("""
            select distinct i from LigneInventaire l join l.inventaire i
            where l.article.id = :articleId and i.entrepot.id = :entrepotId and i.statut in :statuts
            """)
    List<Inventaire> findContenantArticle(@Param("articleId") Long articleId, @Param("entrepotId") Long entrepotId,
                                          @Param("statuts") Collection<StatutInventaire> statuts);

    /** [id article, numero d'inventaire] des articles geles dans l'entrepot. */
    @Query("""
            select l.article.id, i.numero from LigneInventaire l join l.inventaire i
            where i.entrepot.id = :entrepotId and i.statut in :statuts
            """)
    List<Object[]> articlesGeles(@Param("entrepotId") Long entrepotId,
                                 @Param("statuts") Collection<StatutInventaire> statuts);
}
