package mg.working.harahara.entity;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Solde d'une facture : paiements, avoirs et remboursements (sans base de donnees). */
class VenteSoldeTest {

    @Test
    void paiementPartiel() {
        verifier(vente(100_000, 40_000, 0, 0), 60_000, 0, StatutPaiement.PARTIELLE);
    }

    @Test
    void avoirSurFacturePayeeLaisseUnTropPercu() {
        verifier(vente(100_000, 100_000, 30_000, 0), 0, 30_000, StatutPaiement.PAYEE);
    }

    @Test
    void remboursementSoldeLeTropPercu() {
        verifier(vente(100_000, 100_000, 30_000, 10_000), 0, 20_000, StatutPaiement.PAYEE);
        verifier(vente(100_000, 100_000, 30_000, 30_000), 0, 0, StatutPaiement.PAYEE);
    }

    @Test
    void factureEntierementCrediteeEtRemboursee() {
        verifier(vente(100_000, 100_000, 100_000, 100_000), 0, 0, StatutPaiement.SOLDEE_PAR_AVOIR);
    }

    /** Cheque rejete apres le remboursement : le client doit rendre l'argent recu. */
    @Test
    void paiementAnnuleApresRemboursement() {
        verifier(vente(100_000, 0, 30_000, 30_000), 100_000, 0, StatutPaiement.NON_PAYEE);
        verifier(vente(100_000, 0, 100_000, 100_000), 100_000, 0, StatutPaiement.NON_PAYEE);
    }

    /** Alerte « client au comptant » : facture validee, plafond a 0 et reste a payer. */
    @Test
    void comptantImpaye() {
        Vente v = vente(100_000, 0, 0, 0);
        v.setClient(new Client());
        v.setStatut(StatutVente.BROUILLON);
        assertFalse(v.isComptantImpaye());
        v.setStatut(StatutVente.VALIDEE);
        assertTrue(v.isComptantImpaye());
        v.getClient().setPlafondCredit(BigDecimal.TEN);
        assertFalse(v.isComptantImpaye());
        v.getClient().setPlafondCredit(BigDecimal.ZERO);
        v.setMontantPaye(BigDecimal.valueOf(100_000));
        assertFalse(v.isComptantImpaye());
    }

    private static Vente vente(long ttc, long paye, long avoirs, long rembourse) {
        Vente v = new Vente();
        v.setTotalTtc(BigDecimal.valueOf(ttc));
        v.setMontantPaye(BigDecimal.valueOf(paye));
        v.setMontantAvoirs(BigDecimal.valueOf(avoirs));
        v.setMontantRembourse(BigDecimal.valueOf(rembourse));
        return v;
    }

    private static void verifier(Vente v, long reste, long tropPercu, StatutPaiement statut) {
        assertEquals(BigDecimal.valueOf(reste), v.getResteAPayer());
        assertEquals(BigDecimal.valueOf(tropPercu), v.getTropPercu());
        assertEquals(statut, v.getStatutPaiement());
    }
}
