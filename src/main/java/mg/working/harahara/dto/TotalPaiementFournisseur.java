package mg.working.harahara.dto;

import java.math.BigDecimal;
import java.util.List;

/** Total paye aux fournisseurs pour un mode de paiement, lignes annulees exclues. */
public record TotalPaiementFournisseur(String mode, String icone, BigDecimal montant, long nombre) {

    public static TotalPaiementFournisseur somme(List<TotalPaiementFournisseur> totaux) {
        return new TotalPaiementFournisseur("Total", null,
                totaux.stream().map(TotalPaiementFournisseur::montant).reduce(BigDecimal.ZERO, BigDecimal::add),
                totaux.stream().mapToLong(TotalPaiementFournisseur::nombre).sum());
    }
}
