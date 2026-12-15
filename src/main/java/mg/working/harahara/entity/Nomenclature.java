package mg.working.harahara.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Recette d'un produit fini : matieres necessaires pour en fabriquer UNE unite. */
@Entity
@Table(name = "nomenclature")
@Getter
@Setter
@NoArgsConstructor
public class Nomenclature {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id", unique = true, updatable = false)
    private Article article;

    @Column(columnDefinition = "TEXT")
    private String observations;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "modifie_par_id")
    private Utilisateur modifiePar;

    @Column(name = "date_modification", nullable = false)
    private LocalDateTime dateModification = LocalDateTime.now();

    @Version
    private Long version;

    @OneToMany(mappedBy = "nomenclature", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<LigneNomenclature> lignes = new ArrayList<>();

    public void ajouterLigne(LigneNomenclature ligne) {
        ligne.setNomenclature(this);
        lignes.add(ligne);
    }
}
