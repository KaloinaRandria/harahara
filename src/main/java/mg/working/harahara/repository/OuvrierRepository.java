package mg.working.harahara.repository;

import mg.working.harahara.entity.Ouvrier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OuvrierRepository extends JpaRepository<Ouvrier, Long> {

    Optional<Ouvrier> findByNomIgnoreCase(String nom);

    /** Recherche sur le nom ou le telephone ; texte vide = tout ; actif null = tous. */
    @Query("""
            select o from Ouvrier o
            where (:actif is null or o.actif = :actif)
              and (lower(o.nom) like lower(concat('%', :texte, '%'))
                   or lower(coalesce(o.telephone, '')) like lower(concat('%', :texte, '%')))
            """)
    Page<Ouvrier> rechercher(@Param("texte") String texte, @Param("actif") Boolean actif, Pageable pageable);

    List<Ouvrier> findByActifTrueOrderByNomAsc();
}
