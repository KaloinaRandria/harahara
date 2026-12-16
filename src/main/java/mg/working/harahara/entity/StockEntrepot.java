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
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Part du stock d'un article rangee dans un entrepot, en unites de stock. Le CMUP reste sur
 * {@link Stock}, commun a tous les entrepots. Modifie uniquement par StockService.
 */
@Entity
@Table(name = "stock_entrepot")
@Getter
@Setter
@NoArgsConstructor
public class StockEntrepot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id", updatable = false)
    private Article article;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "entrepot_id", updatable = false)
    private Entrepot entrepot;

    @Column(nullable = false, precision = 15, scale = 3)
    private BigDecimal quantite = BigDecimal.ZERO;

    @Column(name = "date_maj", nullable = false)
    private LocalDateTime dateMaj = LocalDateTime.now();

    @Version
    private Long version;

    public StockEntrepot(Article article, Entrepot entrepot) {
        this.article = article;
        this.entrepot = entrepot;
    }

    /** @param variation positive pour une entree, negative pour une sortie */
    public void varier(BigDecimal variation) {
        quantite = quantite.add(variation);
        dateMaj = LocalDateTime.now();
    }
}
