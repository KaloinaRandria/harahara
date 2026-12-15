package mg.working.harahara.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class NomenclatureForm {

    /** null = nouvelle nomenclature. */
    private Long id;

    private Long version;

    /** Produit fini ; fige apres la creation. */
    @NotNull(message = "Choisissez un produit fini")
    private Long articleId;

    @Size(max = 2000, message = "2000 caractères maximum")
    private String observations;

    @Valid
    private List<LigneNomenclatureForm> lignes = new ArrayList<>();

    public void retirerLignesVides() {
        lignes.removeIf(l -> l == null || l.estVide());
    }
}
