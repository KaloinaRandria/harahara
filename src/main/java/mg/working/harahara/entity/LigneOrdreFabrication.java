package mg.working.harahara.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Matiere d'un ordre de fabrication, en unites de stock ; la recette est figee a la creation de l'ordre. */
@Entity
@Table(name = "ligne_ordre_fabrication")
@Getter
@Setter
@NoArgsConstructor
public class LigneOrdreFabrication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ordre_id")
    private OrdreFabrication ordre;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id", updatable = false)
    private Article article;

    /** Quantite prevue par la recette pour une unite de produit fini. */
    @Column(name = "quantite_par_unite", nullable = false, updatable = false, precision = 15, scale = 3)
    private BigDecimal quantiteParUnite;

    /** Quantite confiee a l'ouvrier (peut differer du besoin, ex. barre entiere). */
    @Column(name = "quantite_remise", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantiteRemise;

    /** Matiere non utilisee, qui revient en stock a la cloture. */
    @Column(name = "quantite_rendue", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantiteRendue = BigDecimal.ZERO;

    /** CMUP au moment de la sortie ; null tant que la remise n'est pas validee. */
    @Column(name = "cout_unitaire", precision = 18, scale = 4)
    private BigDecimal coutUnitaire;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "motif_ecart_id")
    private MotifEcart motifEcart;

    private String commentaire;

    /** Besoin selon la recette pour la quantite prevue de l'ordre. */
    public BigDecimal getQuantiteBesoin() {
        return arrondir(quantiteParUnite.multiply(ordre.getQuantitePrevue()));
    }

    /** Consommation selon la recette pour les pieces reellement fabriquees (bonnes et ratees). */
    public BigDecimal getQuantiteTheorique() {
        return arrondir(quantiteParUnite.multiply(ordre.getQuantiteProduite()));
    }

    public BigDecimal getQuantiteConsommee() {
        return quantiteRemise.subtract(quantiteRendue);
    }

    /** Positif : plus de matiere consommee que prevu par la recette. */
    public BigDecimal getEcart() {
        return getQuantiteConsommee().subtract(getQuantiteTheorique());
    }

    public BigDecimal getValeurConsommee() {
        return coutUnitaire == null ? BigDecimal.ZERO : getQuantiteConsommee().multiply(coutUnitaire);
    }

    public BigDecimal getValeurEcart() {
        return coutUnitaire == null ? BigDecimal.ZERO : getEcart().multiply(coutUnitaire);
    }

    private static BigDecimal arrondir(BigDecimal quantite) {
        return quantite.setScale(3, RoundingMode.HALF_UP);
    }
}
