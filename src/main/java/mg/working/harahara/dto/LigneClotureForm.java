package mg.working.harahara.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Retour d'une matiere par l'ouvrier ; motif obligatoire si la consommation differe de la recette. */
@Getter
@Setter
public class LigneClotureForm {

    @NotNull
    private Long ligneId;

    @NotNull(message = "Obligatoire (0 si rien rendu)")
    @DecimalMin(value = "0", message = "Ne peut pas être négative")
    @Digits(integer = 12, fraction = 3, message = "3 décimales maximum")
    private BigDecimal quantiteRendue = BigDecimal.ZERO;

    private Short motifId;

    @Size(max = 255, message = "255 caractères maximum")
    private String commentaire;
}
