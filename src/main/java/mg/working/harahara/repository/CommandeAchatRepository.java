package mg.working.harahara.repository;

import mg.working.harahara.entity.CommandeAchat;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;

public interface CommandeAchatRepository extends JpaRepository<CommandeAchat, Long>,
        JpaSpecificationExecutor<CommandeAchat> {

    /** Liste paginee : le fournisseur est charge dans la meme requete. */
    @Override
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = "fournisseur")
    Page<CommandeAchat> findAll(Specification<CommandeAchat> spec, Pageable pageable);

    /** Detail complet : fournisseur, createur, lignes et articles. */
    @Query("""
            select distinct c from CommandeAchat c
            join fetch c.fournisseur
            join fetch c.creePar
            left join fetch c.lignes l
            left join fetch l.article
            where c.id = :id
            """)
    Optional<CommandeAchat> findAvecDetails(@Param("id") Long id);

    /**
     * Verrou de la commande (SELECT ... FOR UPDATE), a prendre avant de lire ses quantites recues
     * ou ses receptions : saisie, validation, annulation et cloture s'executent l'une apres l'autre.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CommandeAchat c where c.id = :id")
    Optional<CommandeAchat> findPourMiseAJour(@Param("id") Long id);

    /**
     * Reste a payer TTC d'un fournisseur, toutes commandes non annulees : par commande,
     * du (recu HT + TVA au taux fige, arrondie a l'Ariary) - paye, si positif.
     * Une avance sur une commande ne compense pas la dette d'une autre.
     */
    @Query(value = """
            select coalesce(sum(greatest(x.du - x.montant_paye, 0)), 0)
            from (select c.montant_paye,
                         sum(lc.quantite_recue * lc.prix_unitaire)
                           + round(sum(lc.quantite_recue * lc.prix_unitaire) * c.taux_tva / 100, 0) as du
                  from commande_achat c
                  join ligne_commande_achat lc on lc.commande_id = c.id
                  where c.fournisseur_id = :fournisseurId and c.statut_id <> 6
                  group by c.id, c.montant_paye, c.taux_tva) x
            """, nativeQuery = true)
    BigDecimal encoursFournisseur(@Param("fournisseurId") Long fournisseurId);
}
