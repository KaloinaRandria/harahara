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

/**
 * Article commande. La quantite et le prix sont exprimes dans l'unite de commande
 * (le paquet si l'article s'achete par conditionnement) ; la contenance est figee
 * sur la ligne pour que la conversion en unites de stock ne change jamais.
 */
@Entity
@Table(name = "ligne_commande_achat")
@Getter
@Setter
@NoArgsConstructor
public class LigneCommandeAchat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "commande_id")
    private CommandeAchat commande;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id")
    private Article article;

    /** Unite de la quantite commandee (paquet, ou unite de stock). */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "unite_commande_id")
    private Unite uniteCommande;

    /** Unites de stock par unite commandee, figee a l'enregistrement (1 sans conditionnement). */
    @Column(name = "quantite_par_unite", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantiteParUnite = BigDecimal.ONE;

    @Column(name = "quantite_commandee", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantiteCommandee;

    /** Prix HT d'une unite commandee, en Ariary. */
    @Column(name = "prix_unitaire", nullable = false, precision = 18, scale = 2)
    private BigDecimal prixUnitaire;

    /** Cumul recu sur les receptions validees, dans l'unite de commande. */
    @Column(name = "quantite_recue", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantiteRecue = BigDecimal.ZERO;

    public BigDecimal getMontant() {
        return quantiteCommandee.multiply(prixUnitaire);
    }

    public BigDecimal getQuantiteRestante() {
        return quantiteCommandee.subtract(quantiteRecue).max(BigDecimal.ZERO);
    }

    /** La ligne est commandee par conditionnement (paquet...). */
    public boolean isConditionnee() {
        return quantiteParUnite.compareTo(BigDecimal.ONE) != 0;
    }

    /** Quantite commandee convertie en unites de stock (ex. 4 paquets x 100 = 400 pieces). */
    public BigDecimal getQuantiteEnStock() {
        return quantiteCommandee.multiply(quantiteParUnite);
    }
}
