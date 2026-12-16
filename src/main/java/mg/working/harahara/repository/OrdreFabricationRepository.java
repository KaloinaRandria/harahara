package mg.working.harahara.repository;

import jakarta.persistence.LockModeType;
import mg.working.harahara.entity.OrdreFabrication;
import mg.working.harahara.entity.StatutFabrication;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;

public interface OrdreFabricationRepository extends JpaRepository<OrdreFabrication, Long> {

    /** Detail complet : produit, ouvrier, intervenants, lignes, matieres et motifs. */
    @Query("""
            select distinct o from OrdreFabrication o
            join fetch o.article
            join fetch o.ouvrier
            join fetch o.entrepot
            left join fetch o.entrepotProduit
            join fetch o.creePar
            left join fetch o.remiseValideePar
            left join fetch o.clotureSaisiePar
            left join fetch o.clotureValideePar
            left join fetch o.refusePar
            left join fetch o.lignes l
            left join fetch l.article
            left join fetch l.motifEcart
            where o.id = :id
            """)
    Optional<OrdreFabrication> findAvecDetails(@Param("id") Long id);

    /** Verrou de l'ordre (SELECT ... FOR UPDATE), a prendre avant de lire son statut pour le changer. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrdreFabrication o where o.id = :id")
    Optional<OrdreFabrication> findPourMiseAJour(@Param("id") Long id);

    /** Recherche sur le numero, le produit ou l'ouvrier, parmi les statuts donnes, sur la date de l'ordre. */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"article", "ouvrier", "creePar"})
    @Query("""
            select o from OrdreFabrication o
            where o.statut in :statuts
              and o.dateOrdre between :du and :au
              and (lower(o.numero) like lower(concat('%', :texte, '%'))
                   or lower(o.article.reference) like lower(concat('%', :texte, '%'))
                   or lower(o.article.designation) like lower(concat('%', :texte, '%'))
                   or lower(o.ouvrier.nom) like lower(concat('%', :texte, '%')))
            """)
    Page<OrdreFabrication> rechercher(@Param("texte") String texte, @Param("statuts") Collection<StatutFabrication> statuts,
                                      @Param("du") LocalDate du, @Param("au") LocalDate au, Pageable pageable);

    long countByStatutIn(Collection<StatutFabrication> statuts);
}
