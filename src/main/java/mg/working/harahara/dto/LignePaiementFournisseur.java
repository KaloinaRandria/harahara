package mg.working.harahara.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Ligne du journal des paiements fournisseur. */
public record LignePaiementFournisseur(Long id, LocalDate date, Long commandeId, String commande, Long fournisseurId,
                                       String fournisseur, String mode, String icone, String reference,
                                       BigDecimal montant, String saisiPar, LocalDateTime dateSaisie,
                                       boolean annule, String motifAnnulation) {
}
