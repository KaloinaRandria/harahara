package mg.working.harahara.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Solde d'une commande d'achat envers le fournisseur, calcule sans base de donnees.
 * <ul>
 *   <li>La dette nait de la marchandise recue et validee : une echeance par reception,
 *       a la date de reception + delai de paiement.</li>
 *   <li>La TVA est calculee sur le cumul HT au taux fige sur la commande : chaque reception recoit
 *       la difference, si bien que les echeances totalisent exactement le TTC de la commande.</li>
 *   <li>Les paiements sont imputes a la plus ancienne echeance : montant en retard =
 *       du des echeances depassees - regle, s'il est positif.</li>
 * </ul>
 */
public final class SoldeFournisseur {

    /** Reception validee : date et montant HT (quantites recues x prix de la commande). */
    public record Livraison(LocalDate date, BigDecimal montantHt) {
    }

    /** Part du du, TTC, exigible a une date. */
    public record Echeance(LocalDate reception, LocalDate date, BigDecimal montant) {
    }

    private final List<Echeance> echeances;
    private final BigDecimal du;
    private final BigDecimal regle;
    private final BigDecimal montantEnRetard;
    private final LocalDate prochaineEcheance;

    private SoldeFournisseur(List<Echeance> echeances, BigDecimal du, BigDecimal regle,
                             BigDecimal montantEnRetard, LocalDate prochaineEcheance) {
        this.echeances = echeances;
        this.du = du;
        this.regle = regle;
        this.montantEnRetard = montantEnRetard;
        this.prochaineEcheance = prochaineEcheance;
    }

    public static SoldeFournisseur calculer(List<Livraison> livraisons, BigDecimal tauxTva, int delaiJours,
                                            BigDecimal regle, LocalDate aujourdhui) {
        List<Livraison> triees = new ArrayList<>(livraisons);
        triees.sort(Comparator.comparing(Livraison::date));

        List<Echeance> echeances = new ArrayList<>();
        BigDecimal cumulHt = BigDecimal.ZERO;
        BigDecimal cumulTtc = BigDecimal.ZERO;
        for (Livraison l : triees) {
            cumulHt = cumulHt.add(l.montantHt());
            BigDecimal ttc = cumulHt.add(tva(cumulHt, tauxTva));
            echeances.add(new Echeance(l.date(), l.date().plusDays(delaiJours), ttc.subtract(cumulTtc)));
            cumulTtc = ttc;
        }

        BigDecimal paye = regle == null ? BigDecimal.ZERO : regle;
        BigDecimal echu = BigDecimal.ZERO;
        BigDecimal cumul = BigDecimal.ZERO;
        LocalDate prochaine = null;
        for (Echeance e : echeances) {
            cumul = cumul.add(e.montant());
            if (e.date().isBefore(aujourdhui)) {
                echu = echu.add(e.montant());
            }
            if (prochaine == null && cumul.compareTo(paye) > 0) {
                prochaine = e.date();
            }
        }
        return new SoldeFournisseur(List.copyOf(echeances), cumulTtc, paye,
                echu.subtract(paye).max(BigDecimal.ZERO), prochaine);
    }

    /** TVA arrondie a l'Ariary pres, comme CommandeAchat.montantTva. */
    static BigDecimal tva(BigDecimal ht, BigDecimal tauxTva) {
        if (tauxTva == null || tauxTva.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return ht.multiply(tauxTva).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
    }

    public List<Echeance> getEcheances() {
        return echeances;
    }

    /** Du TTC : marchandise recue et validee. */
    public BigDecimal getDu() {
        return du;
    }

    /** Paiements non annules. */
    public BigDecimal getRegle() {
        return regle;
    }

    public BigDecimal getResteAPayer() {
        return du.subtract(regle).max(BigDecimal.ZERO);
    }

    /** Paye d'avance (acompte avant reception) ou en trop. */
    public BigDecimal getAvance() {
        return regle.subtract(du).max(BigDecimal.ZERO);
    }

    /** Part du reste dont l'echeance est depassee (en retard le lendemain de l'echeance). */
    public BigDecimal getMontantEnRetard() {
        return montantEnRetard;
    }

    /** Echeance de la plus ancienne reception non soldee ; null si rien n'est du. */
    public LocalDate getProchaineEcheance() {
        return prochaineEcheance;
    }

    public StatutReglement getStatut() {
        if (getResteAPayer().signum() == 0) {
            if (getAvance().signum() > 0) {
                return StatutReglement.AVANCE;
            }
            return du.signum() > 0 ? StatutReglement.REGLEE : StatutReglement.RIEN_A_PAYER;
        }
        if (montantEnRetard.signum() > 0) {
            return StatutReglement.EN_RETARD;
        }
        return regle.signum() > 0 ? StatutReglement.PARTIELLE : StatutReglement.NON_REGLEE;
    }
}
