package mg.working.harahara.entity;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Solde d'une commande envers le fournisseur : acompte, receptions, echeances et retard (sans base de donnees). */
class SoldeFournisseurTest {

    private static final LocalDate COMMANDE = LocalDate.of(2026, 12, 1);
    private static final BigDecimal SANS_TVA = BigDecimal.ZERO;

    @Test
    void acompteAvantReception() {
        SoldeFournisseur s = solde(List.of(), SANS_TVA, 30, 300_000, COMMANDE);
        verifier(s, 0, 0, 300_000, 0, StatutReglement.AVANCE);
        assertNull(s.getProchaineEcheance());
    }

    /** Exemple du plan : 1 000 000 Ar a 30 jours, acompte de 300 000, deux receptions, deux paiements. */
    @Test
    void exempleDuPlanEtapeParEtape() {
        LocalDate r1 = COMMANDE.plusDays(5);
        LocalDate r2 = COMMANDE.plusDays(12);
        LocalDate jour = COMMANDE.plusDays(15);

        SoldeFournisseur s = solde(List.of(livraison(r1, 600_000)), SANS_TVA, 30, 300_000, jour);
        verifier(s, 600_000, 300_000, 0, 0, StatutReglement.PARTIELLE);
        assertEquals(r1.plusDays(30), s.getProchaineEcheance());

        s = solde(List.of(livraison(r1, 600_000), livraison(r2, 400_000)), SANS_TVA, 30, 300_000, jour);
        verifier(s, 1_000_000, 700_000, 0, 0, StatutReglement.PARTIELLE);

        s = solde(List.of(livraison(r1, 600_000), livraison(r2, 400_000)), SANS_TVA, 30, 1_000_000, jour);
        verifier(s, 1_000_000, 0, 0, 0, StatutReglement.REGLEE);
        assertNull(s.getProchaineEcheance());
    }

    @Test
    void enRetardLeLendemainDeLEcheanceSeulement() {
        LocalDate reception = COMMANDE.plusDays(2);
        List<SoldeFournisseur.Livraison> l = List.of(livraison(reception, 500_000));
        LocalDate echeance = reception.plusDays(30);

        verifier(solde(l, SANS_TVA, 30, 100_000, echeance), 500_000, 400_000, 0, 0, StatutReglement.PARTIELLE);
        verifier(solde(l, SANS_TVA, 30, 100_000, echeance.plusDays(1)), 500_000, 400_000, 0, 400_000,
                StatutReglement.EN_RETARD);
    }

    /** Les paiements soldent d'abord la plus ancienne reception. */
    @Test
    void paiementsImputesALaPlusAncienneReception() {
        LocalDate r1 = COMMANDE;
        LocalDate r2 = COMMANDE.plusDays(40);
        LocalDate jour = COMMANDE.plusDays(45); // r1 echue (J+30), r2 pas encore
        List<SoldeFournisseur.Livraison> l = List.of(livraison(r2, 600_000), livraison(r1, 400_000));

        SoldeFournisseur s = solde(l, SANS_TVA, 30, 500_000, jour);
        verifier(s, 1_000_000, 500_000, 0, 0, StatutReglement.PARTIELLE);
        assertEquals(r2.plusDays(30), s.getProchaineEcheance());

        s = solde(l, SANS_TVA, 30, 300_000, jour);
        verifier(s, 1_000_000, 700_000, 0, 100_000, StatutReglement.EN_RETARD);
        assertEquals(r1.plusDays(30), s.getProchaineEcheance());
    }

    /** Paiement annule : le cumul baisse, le reste remonte. */
    @Test
    void paiementAnnuleFaitRemonterLeReste() {
        List<SoldeFournisseur.Livraison> l = List.of(livraison(COMMANDE, 200_000));
        verifier(solde(l, SANS_TVA, 30, 200_000, COMMANDE), 200_000, 0, 0, 0, StatutReglement.REGLEE);
        verifier(solde(l, SANS_TVA, 30, 0, COMMANDE), 200_000, 200_000, 0, 0, StatutReglement.NON_REGLEE);
    }

    @Test
    void fournisseurAuComptant() {
        List<SoldeFournisseur.Livraison> l = List.of(livraison(COMMANDE, 80_000));
        SoldeFournisseur s = solde(l, SANS_TVA, 0, 0, COMMANDE);
        assertEquals(COMMANDE, s.getProchaineEcheance());
        assertEquals(StatutReglement.NON_REGLEE, s.getStatut());
        assertEquals(StatutReglement.EN_RETARD, solde(l, SANS_TVA, 0, 0, COMMANDE.plusDays(1)).getStatut());
    }

    /** TVA 20 % sur le cumul : 333 333 + 666 667 HT donnent exactement 1 200 000 TTC. */
    @Test
    void tvaSurLeCumulSansEcartDArrondi() {
        SoldeFournisseur s = solde(List.of(livraison(COMMANDE, 333_333), livraison(COMMANDE.plusDays(1), 666_667)),
                BigDecimal.valueOf(20), 30, 0, COMMANDE);
        assertEquals(0, BigDecimal.valueOf(1_200_000).compareTo(s.getDu()), "du " + s.getDu());
        assertEquals(0, BigDecimal.valueOf(400_000).compareTo(s.getEcheances().get(0).montant()));
        assertEquals(0, BigDecimal.valueOf(800_000).compareTo(s.getEcheances().get(1).montant()));
    }

    @Test
    void rienRecuRienPaye() {
        verifier(solde(List.of(), SANS_TVA, 30, 0, COMMANDE), 0, 0, 0, 0, StatutReglement.RIEN_A_PAYER);
    }

    private static SoldeFournisseur.Livraison livraison(LocalDate date, long ht) {
        return new SoldeFournisseur.Livraison(date, BigDecimal.valueOf(ht));
    }

    private static SoldeFournisseur solde(List<SoldeFournisseur.Livraison> livraisons, BigDecimal taux, int delai,
                                          long regle, LocalDate aujourdhui) {
        return SoldeFournisseur.calculer(livraisons, taux, delai, BigDecimal.valueOf(regle), aujourdhui);
    }

    private static void verifier(SoldeFournisseur s, long du, long reste, long avance, long retard, StatutReglement statut) {
        assertEquals(0, BigDecimal.valueOf(du).compareTo(s.getDu()), "du " + s.getDu());
        assertEquals(0, BigDecimal.valueOf(reste).compareTo(s.getResteAPayer()), "reste " + s.getResteAPayer());
        assertEquals(0, BigDecimal.valueOf(avance).compareTo(s.getAvance()), "avance " + s.getAvance());
        assertEquals(0, BigDecimal.valueOf(retard).compareTo(s.getMontantEnRetard()), "retard " + s.getMontantEnRetard());
        assertEquals(statut, s.getStatut());
    }
}
