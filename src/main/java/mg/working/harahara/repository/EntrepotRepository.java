package mg.working.harahara.repository;

import mg.working.harahara.entity.Entrepot;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface EntrepotRepository extends JpaRepository<Entrepot, Long> {

    Optional<Entrepot> findByNomIgnoreCase(String nom);

    Optional<Entrepot> findByPrincipalTrue();

    /** Entrepots actifs, le principal en premier. */
    List<Entrepot> findByActifTrueOrderByPrincipalDescNomAsc();

    /** Recherche sur le nom ou l'adresse ; texte vide = tout ; actif null = tous. */
    @Query("""
            select e from Entrepot e
            where (:actif is null or e.actif = :actif)
              and (lower(e.nom) like lower(concat('%', :texte, '%'))
                   or lower(coalesce(e.adresse, '')) like lower(concat('%', :texte, '%')))
            """)
    Page<Entrepot> rechercher(@Param("texte") String texte, @Param("actif") Boolean actif, Pageable pageable);

    /**
     * Ordres dont les matieres doivent encore revenir dans l'entrepot, ou dont les produits finis
     * doivent y entrer (3 EN_COURS, 4 CLOTURE_A_VALIDER).
     */
    @Query(value = """
            select count(*) from ordre_fabrication
            where statut_id in (3, 4) and (entrepot_id = :id or entrepot_produit_id = :id)
            """, nativeQuery = true)
    long compterOrdresEnCours(@Param("id") Long id);

    /** Documents a valider (1 A_VALIDER d'une reception, 2 A_VALIDER d'une vente ou d'une remise) sur l'entrepot. */
    @Query(value = """
            select (select count(*) from reception where entrepot_id = :id and statut_id = 1)
                 + (select count(*) from vente where entrepot_id = :id and statut_id = 2)
                 + (select count(*) from ordre_fabrication where entrepot_id = :id and statut_id = 2)
            """, nativeQuery = true)
    long compterDocumentsAValider(@Param("id") Long id);
}
