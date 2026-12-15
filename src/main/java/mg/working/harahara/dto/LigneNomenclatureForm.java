package mg.working.harahara.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Une matiere saisie dans la recette, quantite pour une unite de produit fini. */
@Getter
@Setter
public class LigneNomenclatureForm {

    @NotNull(message = "Choisissez une matière")
    private Long articleId;

    @NotNull(message = "Quantité obligatoire")
    @DecimalMin(value = "0.001", message = "Doit être supérieure à 0")
    @Digits(integer = 12, fraction = 3, message = "3 décimales maximum")
    private BigDecimal quantite;

    public boolean estVide() {
        return articleId == null && quantite == null;
    }
}
