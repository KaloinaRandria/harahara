package mg.working.harahara.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * Donnees saisies dans l'ecran de vente. Le numero, le statut, les prix catalogue et
 * les couts ne viennent jamais du formulaire.
 */
@Getter
@Setter
public class VenteForm {

    /** null = nouvelle vente. */
    private Long id;

    /** Version lue a l'ouverture du formulaire (detection des modifications concurrentes). */
    private Long version;

    @NotNull(message = "Choisissez un client")
    private Long clientId;

    /** D'ou sortent les articles. */
    @NotNull(message = "Choisissez un entrepôt")
    private Long entrepotId;

    @Size(max = 2000, message = "2000 caractères maximum")
    private String observations;

    @Valid
    @NotEmpty(message = "Ajoutez au moins un article")
    private List<LigneVenteForm> lignes = new ArrayList<>();

    /** Retire les lignes ajoutees puis laissees vides, avant la validation. */
    public void retirerLignesVides() {
        lignes.removeIf(l -> l == null || l.estVide());
    }
}
