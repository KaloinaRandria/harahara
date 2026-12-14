package mg.working.harahara.repository;

import mg.working.harahara.entity.Fournisseur;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FournisseurRepository extends JpaRepository<Fournisseur, Long> {

    Optional<Fournisseur> findByNomIgnoreCase(String nom);

    /** Recherche sur le nom, le contact ou le NIF ; texte vide = tout ; actif null = tous. */
    @Query("""
            select f from Fournisseur f
            where (:actif is null or f.actif = :actif)
              and (lower(f.nom) like lower(concat('%', :texte, '%'))
                   or lower(coalesce(f.contact, '')) like lower(concat('%', :texte, '%'))
                   or lower(coalesce(f.nif, '')) like lower(concat('%', :texte, '%')))
            """)
    Page<Fournisseur> rechercher(@Param("texte") String texte, @Param("actif") Boolean actif, Pageable pageable);

    List<Fournisseur> findByActifTrueOrderByNomAsc();
}
