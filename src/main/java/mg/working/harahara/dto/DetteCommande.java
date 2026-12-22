package mg.working.harahara.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Commande d'achat non soldee : du TTC recu, paye, reste, part en retard et prochaine echeance. */
public record DetteCommande(Long commandeId, String numero, LocalDate dateCommande, BigDecimal du, BigDecimal paye,
                            BigDecimal reste, BigDecimal retard, LocalDate echeance) {
}
