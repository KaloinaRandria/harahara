package mg.working.harahara.dto;

import mg.working.harahara.entity.Client;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Ce qu'un client doit a ce jour : reste a payer cumule de ses factures validees. */
public record Creance(Client client, BigDecimal reste, Long factures, LocalDate plusAncienne) {

    /** Age de la plus ancienne facture impayee. */
    public long jours() {
        return ChronoUnit.DAYS.between(plusAncienne, LocalDate.now());
    }

    /** Client au comptant (plafond 0) qui doit pourtant de l'argent. */
    public boolean comptantImpaye() {
        return !client.isCreditAutorise();
    }

    public boolean plafondDepasse() {
        return client.isCreditAutorise() && reste.compareTo(client.getPlafondCredit()) > 0;
    }
}
