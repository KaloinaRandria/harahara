package mg.working.harahara.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class OrdreFabricationForm {

    /** null = nouvel ordre. */
    private Long id;

    private Long version;

    /** Produit fini ; fige apres la creation (la recette est recopiee sur l'ordre). */
    @NotNull(message = "Choisissez un produit")
    private Long articleId;

    @NotNull(message = "Choisissez un ouvrier")
    private Long ouvrierId;

    /** D'ou sortent les matieres. */
    @NotNull(message = "Choisissez un entrepôt")
    private Long entrepotId;

    @NotNull(message = "Date obligatoire")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate dateOrdre = LocalDate.now();

    @NotNull(message = "Quantité obligatoire")
    @DecimalMin(value = "0.001", message = "Doit être supérieure à 0")
    @Digits(integer = 12, fraction = 3, message = "3 décimales maximum")
    private BigDecimal quantitePrevue;

    @Size(max = 2000, message = "2000 caractères maximum")
    private String observations;

    @Valid
    private List<LigneRemiseForm> lignes = new ArrayList<>();
}
