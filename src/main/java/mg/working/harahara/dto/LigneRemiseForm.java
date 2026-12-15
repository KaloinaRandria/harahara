package mg.working.harahara.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Matiere a remettre a l'ouvrier. La quantite par unite vient de la recette, jamais du navigateur. */
@Getter
@Setter
public class LigneRemiseForm {

    @NotNull
    private Long articleId;

    @NotNull(message = "Quantité obligatoire")
    @DecimalMin(value = "0.001", message = "Doit être supérieure à 0")
    @Digits(integer = 12, fraction = 3, message = "3 décimales maximum")
    private BigDecimal quantiteRemise;
}
