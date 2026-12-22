package mg.working.harahara.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Donnees de la page d'accueil (tableau de bord).
 *
 * @param ventes  null si l'utilisateur ne voit pas les montants (reserves a ADMIN et CHECKER)
 * @param atelier null si l'utilisateur ne suit pas la fabrication
 */
public record TableauAccueil(ATraiter aTraiter, Ventes ventes, Atelier atelier, SyntheseDettes dettesFournisseurs) {

    /** Ce qui attend une action, a ce jour. */
    public record ATraiter(long receptions, long ventes, long fabrications, long inventaires,
                           long commandesEnRetard, long ruptures) {
    }

    // ===================== Ventes et argent =====================

    /** Ventes validees et avoirs d'une periode ; le net est la difference. */
    public record Synthese(long factures, BigDecimal caHt, BigDecimal cout, BigDecimal ttc,
                           long avoirs, BigDecimal avoirsHt, BigDecimal avoirsCout, BigDecimal avoirsTtc) {
        public BigDecimal caNet() {
            return caHt.subtract(avoirsHt);
        }

        public BigDecimal margeNette() {
            return caNet().subtract(cout.subtract(avoirsCout));
        }

        /** Marge en % du CA net ; null sans CA. */
        public BigDecimal tauxMarque() {
            return pourcentage(margeNette(), caNet());
        }

        public BigDecimal ttcNet() {
            return ttc.subtract(avoirsTtc);
        }
    }

    /** Marge d'un article sur la periode, avoirs deduits ; quantite en unites de stock. */
    public record MargeArticle(String reference, String designation, BigDecimal quantite, String unite,
                               BigDecimal caHt, BigDecimal cout) {
        public BigDecimal marge() {
            return caHt.subtract(cout);
        }

        public BigDecimal tauxMarque() {
            return pourcentage(marge(), caHt);
        }
    }

    /**
     * Courbe du CA net. {@code caPrecedent} est aligne rang par rang sur {@code ca} ; null quand la
     * periode precedente est plus courte.
     */
    public record Courbe(boolean parJour, List<String> libelles, List<BigDecimal> ca, List<BigDecimal> caPrecedent,
                         String periode, String periodePrecedente) {
    }

    /** CA net et marge nette des 12 derniers mois, mois vides compris. */
    public record VentesParMois(List<String> mois, List<BigDecimal> ca, List<BigDecimal> marge) {
    }

    /** @param evolutionCa variation en % par rapport a la periode precedente, null si elle n'a pas de CA */
    public record Ventes(Synthese synthese, BigDecimal evolutionCa, Courbe courbe, VentesParMois parMois,
                         List<MargeArticle> articles, List<TotalEncaissement> encaissements,
                         List<Creance> creances) {
        public TotalEncaissement totalEncaisse() {
            return TotalEncaissement.somme(encaissements);
        }

        public BigDecimal totalCreances() {
            return creances.stream().map(Creance::reste).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    // ===================== Fabrication et stock =====================

    /** Ordres termines sur une periode (date de validation de la cloture). */
    public record Production(long ordres, BigDecimal bonnes, BigDecimal ratees) {
        /** Pieces ratees en % des pieces fabriquees ; null sans production. */
        public BigDecimal tauxRebut() {
            return pourcentage(ratees, bonnes.add(ratees));
        }
    }

    public record ProductionParMois(List<String> mois, List<BigDecimal> bonnes, List<BigDecimal> ratees) {
        public boolean vide() {
            return bonnes.stream().allMatch(v -> v.signum() == 0) && ratees.stream().allMatch(v -> v.signum() == 0);
        }
    }

    /**
     * Nombre de pieces realisables avec le stock actuel si toutes les matieres servaient a ce seul produit,
     * et la matiere qui limite.
     */
    public record Fabricable(String reference, String designation, BigDecimal enStock, BigDecimal possible,
                             String matiere, BigDecimal matiereEnStock, String uniteMatiere) {
    }

    /** Matiere consommee au-dela (+) ou en dessous (-) de la recette ; valeur null si montants masques. */
    public record EcartMatiere(String reference, String designation, BigDecimal quantite, String unite, BigDecimal valeur) {
    }

    public record ValeurStock(String type, BigDecimal valeur) {
    }

    /** Montants de l'atelier, reserves a ADMIN et CHECKER. */
    public record MontantsAtelier(BigDecimal matieresChezOuvriers, List<ValeurStock> stock) {
        public BigDecimal totalStock() {
            return stock.stream().map(ValeurStock::valeur).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    /** @param montants null si l'utilisateur ne voit pas les montants */
    public record Atelier(Production production, long ordresChezOuvriers, ProductionParMois parMois,
                          List<Fabricable> fabricables, List<EcartMatiere> ecarts, MontantsAtelier montants) {
    }

    private static BigDecimal pourcentage(BigDecimal partie, BigDecimal total) {
        return total.signum() == 0 ? null
                : partie.multiply(BigDecimal.valueOf(100)).divide(total, 1, RoundingMode.HALF_UP);
    }
}
