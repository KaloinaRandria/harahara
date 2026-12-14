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

/**
 * Ligne de vente, a la piece ou au conditionnement. L'unite vendue, la contenance, le prix
 * et le cout sont figes (snapshot), jamais relus du catalogue apres coup. Quantite et prix
 * sont exprimes dans l'unite vendue ; le cout est celui de l'unite de stock (CMUP).
 */
@Entity
@Table(name = "ligne_vente")
@Getter
@Setter
@NoArgsConstructor
public class LigneVente {

    private static final BigDecimal CENT = BigDecimal.valueOf(100);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vente_id")
    private Vente vente;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id")
    private Article article;

    /** Unite vendue : unite de stock, ou conditionnement (paquet). */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "unite_vente_id")
    private Unite uniteVente;

    /** Unites de stock par unite vendue (1 a la piece, 100 au paquet de 100). */
    @Column(name = "quantite_par_unite", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantiteParUnite = BigDecimal.ONE;

    @Column(nullable = false, precision = 15, scale = 3)
    private BigDecimal quantite;

    @Column(name = "prix_catalogue_ht", nullable = false, precision = 18, scale = 2)
    private BigDecimal prixCatalogueHt;

    @Column(name = "remise_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal remisePct = BigDecimal.ZERO;

    /** Prix net de l'unite vendue apres remise. */
    @Column(name = "prix_unitaire_ht", nullable = false, precision = 18, scale = 2)
    private BigDecimal prixUnitaireHt;

    @Column(name = "montant_ht", nullable = false, precision = 18, scale = 2)
    private BigDecimal montantHt;

    /** Quantite deja creditee par avoir, dans l'unite vendue. */
    @Column(name = "quantite_avoir", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantiteAvoir = BigDecimal.ZERO;

    /** CMUP de l'unite de stock fige a la validation. */
    @Column(name = "cout_unitaire", precision = 18, scale = 4)
    private BigDecimal coutUnitaire;

    /**
     * Applique le prix catalogue, le prix negocie et la quantite, et calcule la remise et le montant.
     * La remise en % est deduite du prix negocie, arrondie au centieme SUPERIEUR pour que le
     * controle du plafond ne laisse jamais passer un depassement.
     *
     * @param prixNegocie null = vendu au prix catalogue (aucune remise)
     */
    public void appliquer(BigDecimal prixCatalogue, BigDecimal prixNegocie, BigDecimal qte) {
        prixCatalogueHt = prixCatalogue;
        quantite = qte;
        if (prixNegocie == null || prixNegocie.compareTo(prixCatalogue) >= 0) {
            prixUnitaireHt = prixCatalogue.setScale(2, RoundingMode.HALF_UP);
            remisePct = BigDecimal.ZERO;
        } else {
            prixUnitaireHt = prixNegocie.setScale(2, RoundingMode.HALF_UP);
            remisePct = prixCatalogue.subtract(prixUnitaireHt).multiply(CENT)
                    .divide(prixCatalogue, 2, RoundingMode.UP).min(CENT);
        }
        montantHt = prixUnitaireHt.multiply(qte).setScale(2, RoundingMode.HALF_UP);
    }

    /** Quantite qui peut encore etre creditee par un avoir, dans l'unite vendue. */
    public BigDecimal getQuantiteCreditable() {
        return quantite.subtract(quantiteAvoir).max(BigDecimal.ZERO);
    }

    /** Vendue au conditionnement (paquet...) plutot qu'a l'unite de stock. */
    public boolean isConditionnee() {
        return quantiteParUnite.compareTo(BigDecimal.ONE) != 0;
    }

    /** Quantite sortie du stock, en unites de stock (ex. 2 paquets x 100 = 200 pieces). */
    public BigDecimal getQuantiteEnStock() {
        return quantite.multiply(quantiteParUnite);
    }

    /** Prix net ramene a l'unite de stock (comparable au CMUP). */
    public BigDecimal getPrixNetParUniteStock() {
        return prixUnitaireHt.divide(quantiteParUnite, 4, RoundingMode.HALF_UP);
    }

    /** Vendu sous le prix catalogue (prix negocie avec le client) ? */
    public boolean isPrixNegocie() {
        return prixUnitaireHt.compareTo(prixCatalogueHt) < 0;
    }

    public BigDecimal getMontantBrutHt() {
        return prixCatalogueHt.multiply(quantite);
    }

    /** Cout de la ligne au CMUP fige (connu apres validation, 0 avant). */
    public BigDecimal getCout() {
        return coutUnitaire == null ? BigDecimal.ZERO : coutUnitaire.multiply(getQuantiteEnStock());
    }

    /** Marge de la ligne (connue apres validation). */
    public BigDecimal getMarge() {
        return coutUnitaire == null ? null : montantHt.subtract(getCout()).setScale(0, RoundingMode.HALF_UP);
    }
}
