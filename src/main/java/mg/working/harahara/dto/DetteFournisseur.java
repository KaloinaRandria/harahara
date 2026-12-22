package mg.working.harahara.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Dette envers un fournisseur a une date : reste a payer de ses commandes non soldees, dont en retard. */
public record DetteFournisseur(Long fournisseurId, String nom, String telephone, BigDecimal plafond,
                               BigDecimal reste, long commandes, LocalDate plusAncienneEcheance, BigDecimal retard) {

    public boolean isPlafondDepasse() {
        return plafond != null && reste.compareTo(plafond) > 0;
    }
}
