package mg.working.harahara.repository;

import mg.working.harahara.entity.Avoir;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AvoirRepository extends JpaRepository<Avoir, Long> {

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD,
            attributePaths = {"saisiPar", "lignes", "lignes.ligneVente", "lignes.ligneVente.article"})
    List<Avoir> findByVenteIdOrderByIdAsc(Long venteId);

    /** Recherche sur le numero d'avoir, le numero de facture ou le nom du client (texte vide = tout), sur une periode. */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"vente", "vente.client", "saisiPar"})
    @Query("""
            select a from Avoir a
            where a.dateAvoir between :du and :au
              and (lower(a.numero) like lower(concat('%', :texte, '%'))
                   or lower(a.vente.numero) like lower(concat('%', :texte, '%'))
                   or lower(a.vente.client.nom) like lower(concat('%', :texte, '%')))
            """)
    Page<Avoir> rechercher(@Param("texte") String texte, @Param("du") LocalDate du, @Param("au") LocalDate au,
                           Pageable pageable);

    /** Derniers avoirs d'un client (fiche client). */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"vente", "saisiPar"})
    List<Avoir> findTop10ByVenteClientIdOrderByIdDesc(Long clientId);

    /** Detail d'un avoir : facture, client, auteur, lignes et articles. */
    @Query("""
            select distinct a from Avoir a
            join fetch a.vente v
            join fetch v.client
            join fetch a.entrepot
            join fetch a.saisiPar
            left join fetch a.lignes la
            left join fetch la.ligneVente lv
            left join fetch lv.article
            where a.id = :id
            """)
    Optional<Avoir> findAvecDetails(@Param("id") Long id);
}
