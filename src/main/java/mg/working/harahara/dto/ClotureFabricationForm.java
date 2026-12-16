package mg.working.harahara.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Ce que l'ouvrier rend a la fin de l'ordre. */
@Getter
@Setter
public class ClotureFabricationForm {

    private Long version;

    @NotNull(message = "Obligatoire (0 si aucune)")
    @DecimalMin(value = "0", message = "Ne peut pas être négative")
    @Digits(integer = 12, fraction = 3, message = "3 décimales maximum")
    private BigDecimal quantiteBonne;

    @NotNull(message = "Obligatoire (0 si aucune)")
    @DecimalMin(value = "0", message = "Ne peut pas être négative")
    @Digits(integer = 12, fraction = 3, message = "3 décimales maximum")
    private BigDecimal quantiteRatee = BigDecimal.ZERO;

    /** Ou sont ranges les produits finis. */
    @NotNull(message = "Choisissez un entrepôt")
    private Long entrepotProduitId;

    /** Montant global pour l'ordre ; facultatif (vide = 0). */
    @DecimalMin(value = "0", message = "Ne peut pas être négative")
    @Digits(integer = 16, fraction = 2, message = "2 décimales maximum")
    private BigDecimal mainOeuvre;

    @Size(max = 2000, message = "2000 caractères maximum")
    private String observations;

    @Valid
    private List<LigneClotureForm> lignes = new ArrayList<>();
}
