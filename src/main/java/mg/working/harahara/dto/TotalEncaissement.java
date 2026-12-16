package mg.working.harahara.dto;

import java.math.BigDecimal;
import java.util.List;

/** Totaux du journal pour un mode de paiement, lignes annulees exclues. */
public record TotalEncaissement(String mode, String icone, BigDecimal encaisse, BigDecimal rembourse) {

    public BigDecimal net() {
        return encaisse.subtract(rembourse);
    }

    public static TotalEncaissement somme(List<TotalEncaissement> totaux) {
        return new TotalEncaissement("Total", null,
                totaux.stream().map(TotalEncaissement::encaisse).reduce(BigDecimal.ZERO, BigDecimal::add),
                totaux.stream().map(TotalEncaissement::rembourse).reduce(BigDecimal.ZERO, BigDecimal::add));
    }
}
