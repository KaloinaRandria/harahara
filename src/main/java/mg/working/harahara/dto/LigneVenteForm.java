package mg.working.harahara.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Ligne saisie par le vendeur. Le client achete a la piece (unite de stock) ou au
 * conditionnement (paquet) si l'article en a un. Le prix catalogue ne vient JAMAIS du
 * formulaire : il est relu dans le catalogue selon l'unite choisie. Quantite et prix
 * negocie sont exprimes dans cette unite ; prix negocie vide = prix catalogue.
 */
@Getter
@Setter
@NoArgsConstructor
public class LigneVenteForm {

    @NotNull(message = "Choisissez un article")
    private Long articleId;

    /** true = vendu au conditionnement (paquet), false = a l'unite de stock. */
    private boolean conditionnement;

    @NotNull(message = "Quantité obligatoire")
    @DecimalMin(value = "0.001", message = "Doit être supérieure à 0")
    @Digits(integer = 12, fraction = 3, message = "3 décimales maximum")
    private BigDecimal quantite;

    /** Prix unitaire negocie avec le client (dans l'unite vendue) ; vide = prix catalogue. */
    @DecimalMin(value = "0.01", message = "Doit être supérieur à 0")
    @Digits(integer = 16, fraction = 2, message = "2 décimales maximum")
    private BigDecimal prixNegocie;

    public LigneVenteForm(Long articleId, boolean conditionnement, BigDecimal quantite, BigDecimal prixNegocie) {
        this.articleId = articleId;
        this.conditionnement = conditionnement;
        this.quantite = quantite;
        this.prixNegocie = prixNegocie;
    }

    /** Ligne ajoutee dans l'ecran mais laissee totalement vide. */
    public boolean estVide() {
        return articleId == null && quantite == null && prixNegocie == null;
    }
}
