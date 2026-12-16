package mg.working.harahara.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Saisie d'un transfert : une ligne par article en stock dans l'entrepot source ; quantite vide = pas deplace. */
@Getter
@Setter
public class TransfertForm {

    @NotNull(message = "Choisissez l'entrepôt de départ")
    private Long sourceId;

    @NotNull(message = "Choisissez l'entrepôt d'arrivée")
    private Long destinationId;

    @NotNull(message = "Date obligatoire")
    @PastOrPresent(message = "La date ne peut pas être dans le futur")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate dateTransfert = LocalDate.now();

    @Size(max = 2000, message = "2000 caractères maximum")
    private String observations;

    @Valid
    private List<Ligne> lignes = new ArrayList<>();

    @Getter
    @Setter
    @NoArgsConstructor
    public static class Ligne {

        @NotNull
        private Long articleId;

        @DecimalMin(value = "0", message = "Ne peut pas être négative")
        @Digits(integer = 12, fraction = 3, message = "3 décimales maximum")
        private BigDecimal quantite;

        public Ligne(Long articleId) {
            this.articleId = articleId;
        }
    }
}
