package mg.working.harahara.repository;

import mg.working.harahara.dto.Creance;
import mg.working.harahara.entity.StatutVente;
import jakarta.persistence.LockModeType;
import mg.working.harahara.entity.Vente;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface VenteRepository extends JpaRepository<Vente, Long> {

    /** Detail complet : client, vendeur, controleur, lignes et articles. */
    @Query("""
            select distinct v from Vente v
            join fetch v.client
            join fetch v.entrepot
            join fetch v.vendeur
            left join fetch v.controleur
            left join fetch v.lignes l
            left join fetch l.article
            where v.id = :id
            """)
    Optional<Vente> findAvecDetails(@Param("id") Long id);

    /**
     * Recherche sur le numero de facture ou le nom du client (texte vide = tout), sur une periode
     * de vente ; statut null = tous.
     */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"client", "vendeur"})
    @Query("""
            select v from Vente v
            where (:statut is null or v.statut = :statut)
              and v.dateVente between :du and :au
              and (lower(coalesce(v.numero, '')) like lower(concat('%', :texte, '%'))
                   or lower(v.client.nom) like lower(concat('%', :texte, '%')))
            """)
    Page<Vente> rechercher(@Param("texte") String texte, @Param("statut") StatutVente statut,
                           @Param("du") LocalDate du, @Param("au") LocalDate au, Pageable pageable);

    long countByStatut(StatutVente statut);

    /** Verrou de la facture pour les paiements et avoirs (deux encaissements simultanes ne depassent pas le reste a payer). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from Vente v where v.id = :id")
    Optional<Vente> findPourMiseAJour(@Param("id") Long id);

    /** Encours d'un client : reste a payer cumule de ses factures validees. */
    @Query("""
            select coalesce(sum(v.totalTtc - v.montantAvoirs - v.montantPaye + v.montantRembourse), 0) from Vente v
            where v.client.id = :clientId and v.statut = :validee
              and v.totalTtc - v.montantAvoirs - v.montantPaye + v.montantRembourse > 0
            """)
    BigDecimal encoursClient(@Param("clientId") Long clientId, @Param("validee") StatutVente validee);

    default BigDecimal encoursClient(Long clientId) {
        return encoursClient(clientId, StatutVente.VALIDEE);
    }

    /** Factures validees avec un reste a payer (filtre « impayees »). */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = {"client", "vendeur"})
    @Query("""
            select v from Vente v
            where v.statut = :validee
              and v.totalTtc - v.montantAvoirs - v.montantPaye + v.montantRembourse > 0
              and v.dateVente between :du and :au
              and (lower(coalesce(v.numero, '')) like lower(concat('%', :texte, '%'))
                   or lower(v.client.nom) like lower(concat('%', :texte, '%')))
            """)
    Page<Vente> rechercherImpayees(@Param("texte") String texte, @Param("validee") StatutVente validee,
                                   @Param("du") LocalDate du, @Param("au") LocalDate au, Pageable pageable);

    /** Creances a ce jour, un client par ligne, le plus gros montant d'abord (factures sans trop-percu). */
    @Query("""
            select new mg.working.harahara.dto.Creance(c, sum(v.totalTtc - v.montantAvoirs - v.montantPaye + v.montantRembourse),
                                                       count(v), min(v.dateVente))
            from Vente v join v.client c
            where v.statut = :validee
              and v.totalTtc - v.montantAvoirs - v.montantPaye + v.montantRembourse > 0
            group by c
            order by sum(v.totalTtc - v.montantAvoirs - v.montantPaye + v.montantRembourse) desc, c.nom
            """)
    List<Creance> creances(@Param("validee") StatutVente validee);

    /** Encours de plusieurs clients en une requete : [id du client, reste a payer] ; absent = rien a payer. */
    @Query("""
            select v.client.id, sum(v.totalTtc - v.montantAvoirs - v.montantPaye + v.montantRembourse) from Vente v
            where v.client.id in :clientIds and v.statut = :validee
              and v.totalTtc - v.montantAvoirs - v.montantPaye + v.montantRembourse > 0
            group by v.client.id
            """)
    List<Object[]> encoursClients(@Param("clientIds") Collection<Long> clientIds, @Param("validee") StatutVente validee);

    /** Factures impayees d'un client, la plus ancienne d'abord. */
    @Query("""
            select v from Vente v
            where v.client.id = :clientId and v.statut = :validee
              and v.totalTtc - v.montantAvoirs - v.montantPaye + v.montantRembourse > 0
            order by v.dateVente, v.id
            """)
    Page<Vente> impayeesClient(@Param("clientId") Long clientId, @Param("validee") StatutVente validee, Pageable pageable);
}
