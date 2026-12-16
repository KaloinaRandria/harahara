package mg.working.harahara.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class ReceptionForm {

    /** null = nouvelle reception. */
    private Long id;

    private Long version;

    @NotNull
    private Long commandeId;

    @NotNull(message = "Date obligatoire")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate dateReception = LocalDate.now();

    /** Ou la marchandise est rangee. */
    @NotNull(message = "Choisissez un entrepôt")
    private Long entrepotId;

    @Size(max = 2000, message = "2000 caractères maximum")
    private String observations;

    @Valid
    private List<LigneReceptionForm> lignes = new ArrayList<>();
}
