package mg.working.harahara.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Donnees saisies dans l'ecran de commande. On n'expose pas l'entite directement :
 * le numero, le statut, le createur, le conditionnement et les quantites recues
 * ne sont pas modifiables par formulaire.
 */
@Getter
@Setter
public class CommandeAchatForm {

    /** null = nouvelle commande. */
    private Long id;

    /** Version lue a l'ouverture du formulaire (detection des modifications concurrentes). */
    private Long version;

    @NotNull(message = "Choisissez un fournisseur")
    private Long fournisseurId;

    @NotNull(message = "Date obligatoire")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate dateCommande = LocalDate.now();

    @NotNull(message = "Date obligatoire")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate dateLivraisonPrevue;

    @Size(max = 2000, message = "2000 caractères maximum")
    private String observations;

    /** Delai de paiement en jours apres la reception ; vide = celui du fournisseur. */
    @Min(value = 0, message = "Le délai ne peut pas être négatif")
    @Max(value = 365, message = "365 jours maximum")
    private Integer delaiPaiementJours;

    @Valid
    @NotEmpty(message = "Ajoutez au moins un article")
    private List<LigneCommandeForm> lignes = new ArrayList<>();

    /** Retire les lignes ajoutees puis laissees vides, avant la validation. */
    public void retirerLignesVides() {
        lignes.removeIf(l -> l == null || l.estVide());
    }
}
