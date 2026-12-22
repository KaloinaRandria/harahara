package mg.working.harahara.dto;

import java.math.BigDecimal;

/** Dettes fournisseurs a une date : total, dont en retard, et ce qui arrive a echeance dans les 7 jours. */
public record SyntheseDettes(BigDecimal total, BigDecimal retard, BigDecimal aPayerSemaine) {

    public static final SyntheseDettes VIDE = new SyntheseDettes(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
}
