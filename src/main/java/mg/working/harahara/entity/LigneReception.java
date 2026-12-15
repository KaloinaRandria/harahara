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
 * Article recu. Les quantites sont dans l'unite de la ligne de commande (le paquet si l'article
 * est conditionne) ; contenance et prix viennent de cette ligne, ou ils sont figes.
 */
@Entity
@Table(name = "ligne_reception")
@Getter
@Setter
@NoArgsConstructor
public class LigneReception {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reception_id")
    private Reception reception;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ligne_commande_id")
    private LigneCommandeAchat ligneCommande;

    /** Quantite arrivee en bon etat : c'est elle qui entre en stock. */
    @Column(name = "quantite_recue", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantiteRecue = BigDecimal.ZERO;

    /** Quantite refusee (abimee, incomplete...) : tracee, n'entre pas en stock et reste a recevoir. */
    @Column(name = "quantite_refusee", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantiteRefusee = BigDecimal.ZERO;

    private String commentaire;

    /** Quantite recue convertie en unites de stock (ex. 3 paquets x 100 = 300 pieces). */
    public BigDecimal getQuantiteEnStock() {
        return quantiteRecue.multiply(ligneCommande.getQuantiteParUnite());
    }

    /** Cout HT d'une unite de stock (ex. paquet de 100 a 12 000 Ar = 120 Ar la piece). */
    public BigDecimal getCoutUnitaireStock() {
        return ligneCommande.getPrixUnitaire()
                .divide(ligneCommande.getQuantiteParUnite(), 4, RoundingMode.HALF_UP);
    }

    public BigDecimal getValeurRecue() {
        return quantiteRecue.multiply(ligneCommande.getPrixUnitaire());
    }
}
