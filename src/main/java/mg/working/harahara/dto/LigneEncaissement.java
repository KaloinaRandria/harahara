package mg.working.harahara.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Ligne du journal des encaissements : un paiement, ou un remboursement de trop-percu (argent rendu). */
public record LigneEncaissement(Long id, boolean remboursement, LocalDate date, Long venteId, String facture,
                                String client, String mode, String icone, String reference, BigDecimal montant,
                                String saisiPar, LocalDateTime dateSaisie, boolean annule, String motifAnnulation) {

    public String type() {
        return remboursement ? "Remboursement" : "Paiement";
    }
}
