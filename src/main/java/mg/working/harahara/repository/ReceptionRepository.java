package mg.working.harahara.repository;

import mg.working.harahara.entity.Reception;
import mg.working.harahara.entity.StatutReception;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ReceptionRepository extends JpaRepository<Reception, Long> {

    /** Detail complet : commande, fournisseur, utilisateurs, lignes et articles. */
    @Query("""
            select distinct r from Reception r
            join fetch r.commande c
            join fetch c.fournisseur
            join fetch r.entrepot
            join fetch r.saisiPar
            left join fetch r.validePar
            left join fetch r.lignes l
            left join fetch l.ligneCommande lc
            left join fetch lc.article
            where r.id = :id
            """)
    Optional<Reception> findAvecDetails(@Param("id") Long id);

    /** Identifiant seul : permet de verrouiller la commande AVANT de charger la reception. */
    @Query("select r.commande.id from Reception r where r.id = :id")
    Optional<Long> findCommandeId(@Param("id") Long id);

    /** Recherche sur le numero de reception, de commande ou le fournisseur ; statut null = tous. */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"commande", "commande.fournisseur", "saisiPar"})
    @Query("""
            select r from Reception r
            where (:statut is null or r.statut = :statut)
              and (lower(r.numero) like lower(concat('%', :texte, '%'))
                   or lower(r.commande.numero) like lower(concat('%', :texte, '%'))
                   or lower(r.commande.fournisseur.nom) like lower(concat('%', :texte, '%')))
            """)
    Page<Reception> rechercher(@Param("texte") String texte, @Param("statut") StatutReception statut, Pageable pageable);

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"saisiPar", "validePar"})
    List<Reception> findByCommandeIdOrderByIdDesc(Long commandeId);

    boolean existsByCommandeId(Long commandeId);

    boolean existsByCommandeIdAndStatutIn(Long commandeId, Collection<StatutReception> statuts);

    /** Reception a valider ou a corriger : bloque une autre saisie, l'annulation et la cloture de la commande. */
    default boolean existeEnAttente(Long commandeId) {
        return existsByCommandeIdAndStatutIn(commandeId, List.of(StatutReception.A_VALIDER, StatutReception.REJETEE));
    }

    long countByStatut(StatutReception statut);

    /**
     * Receptions validees d'une commande : [date de reception, montant HT recu au prix de la commande].
     * Base du du fournisseur (SoldeFournisseur) : une echeance par reception.
     */
    @Query("""
            select r.dateReception, sum(lr.quantiteRecue * lc.prixUnitaire)
            from Reception r join r.lignes lr join lr.ligneCommande lc
            where r.commande.id = :commandeId and r.statut = :statut
            group by r.id, r.dateReception
            order by r.dateReception, r.id
            """)
    List<Object[]> montantsRecus(@Param("commandeId") Long commandeId, @Param("statut") StatutReception statut);
}
