package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.TableauAccueil;
import mg.working.harahara.dto.TableauAccueil.ATraiter;
import mg.working.harahara.dto.TableauAccueil.Atelier;
import mg.working.harahara.dto.TableauAccueil.Courbe;
import mg.working.harahara.dto.TableauAccueil.EcartMatiere;
import mg.working.harahara.dto.TableauAccueil.MontantsAtelier;
import mg.working.harahara.dto.TableauAccueil.ProductionParMois;
import mg.working.harahara.dto.TableauAccueil.Synthese;
import mg.working.harahara.dto.TableauAccueil.Ventes;
import mg.working.harahara.dto.TableauAccueil.VentesParMois;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.CommandeAchatRepository;
import mg.working.harahara.repository.CommandeAchatSpecifications;
import mg.working.harahara.repository.DetteFournisseurRepository;
import mg.working.harahara.repository.EncaissementRepository;
import mg.working.harahara.repository.StockRepository;
import mg.working.harahara.repository.TableauBordRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Indicateurs, tableaux et series de la page d'accueil. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AccueilService {

    private static final int NB_MOIS = 12;
    private static final int NB_ARTICLES = 10;
    /** Au-dela, la courbe du CA passe d'un point par jour a un point par mois. */
    private static final int MAX_JOURS_COURBE = 92;
    private static final Locale FR = Locale.FRANCE;
    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM", FR);

    private final VenteService venteService;
    private final ReceptionService receptionService;
    private final OrdreFabricationService ordreService;
    private final InventaireService inventaireService;
    private final CommandeAchatRepository commandeRepository;
    private final StockRepository stockRepository;
    private final EncaissementRepository encaissementRepository;
    private final TableauBordRepository tableauRepository;
    private final DetteFournisseurRepository detteRepository;

    /**
     * @param financier montants (CA, marges, creances, dettes fournisseurs, valeurs) : calcules seulement pour ADMIN et CHECKER
     * @param atelier   suivi de la fabrication, sans montants si {@code financier} est faux
     * @param periode   periode analysee, avec ses deux bornes
     */
    public TableauAccueil tableau(boolean financier, boolean atelier, FiltrePeriode periode) {
        if (periode.du().isAfter(periode.au())) {
            throw new RegleMetierException("La date de début doit être antérieure ou égale à la date de fin.");
        }
        ATraiter aTraiter = new ATraiter(receptionService.nombreAValider(), venteService.nombreAValider(),
                ordreService.nombreAValider(), inventaireService.nombreAValider(),
                commandeRepository.count(CommandeAchatSpecifications.enRetard(true)),
                stockRepository.compterRuptures());
        return new TableauAccueil(aTraiter, financier ? ventes(periode) : null,
                atelier ? atelier(financier, periode) : null,
                financier ? detteRepository.synthese(LocalDate.now()) : null);
    }

    private Ventes ventes(FiltrePeriode periode) {
        LocalDate du = periode.du();
        LocalDate au = periode.au();
        LocalDate[] precedente = periodePrecedente(du, au);
        Synthese synthese = tableauRepository.synthese(du, au);
        BigDecimal evolution = evolution(synthese.caNet(),
                tableauRepository.synthese(precedente[0], precedente[1]).caNet());

        Map<YearMonth, BigDecimal[]> parMois = tableauRepository.ventesParMois(debutHistorique(), LocalDate.now());
        return new Ventes(synthese, evolution, courbe(du, au, precedente[0], precedente[1]),
                new VentesParMois(libellesMois(), serie(parMois, 0), serie(parMois, 1)),
                tableauRepository.margesParArticle(du, au, NB_ARTICLES),
                encaissementRepository.totaux("", null, periode).stream()
                        .sorted((a, b) -> b.net().compareTo(a.net())).toList(),
                venteService.creances());
    }

    private Atelier atelier(boolean financier, FiltrePeriode periode) {
        Map<YearMonth, BigDecimal[]> parMois = tableauRepository.productionParMois(debutHistorique(), LocalDate.now());
        List<EcartMatiere> ecarts = tableauRepository.ecartsMatiere(periode.du(), periode.au());
        if (!financier) {
            ecarts = ecarts.stream()
                    .map(e -> new EcartMatiere(e.reference(), e.designation(), e.quantite(), e.unite(), null)).toList();
        }
        return new Atelier(tableauRepository.production(periode.du(), periode.au()),
                tableauRepository.ordresChezOuvriers(),
                new ProductionParMois(libellesMois(), serie(parMois, 0), serie(parMois, 1)),
                tableauRepository.fabricables(), ecarts,
                financier ? new MontantsAtelier(tableauRepository.valeurMatieresChezOuvriers(),
                        tableauRepository.valeurStockParType()) : null);
    }

    // ===================== 12 derniers mois =====================

    private static LocalDate debutHistorique() {
        return YearMonth.now().minusMonths(NB_MOIS - 1L).atDay(1);
    }

    private static List<YearMonth> douzeMois() {
        List<YearMonth> mois = new ArrayList<>();
        for (int i = NB_MOIS - 1; i >= 0; i--) {
            mois.add(YearMonth.now().minusMonths(i));
        }
        return mois;
    }

    private static List<String> libellesMois() {
        return douzeMois().stream().map(AccueilService::libelleMois).toList();
    }

    /** Une valeur par mois, 0 pour un mois sans activite. */
    private static List<BigDecimal> serie(Map<YearMonth, BigDecimal[]> donnees, int rang) {
        return douzeMois().stream()
                .map(m -> donnees.containsKey(m) ? donnees.get(m)[rang] : BigDecimal.ZERO).toList();
    }

    // ===================== Courbe du CA =====================

    /**
     * Un point par jour si la periode est courte, sinon par mois. La periode precedente est alignee
     * rang par rang (1er jour avec 1er jour, etc.).
     */
    private Courbe courbe(LocalDate du, LocalDate au, LocalDate duPrec, LocalDate auPrec) {
        boolean parJour = ChronoUnit.DAYS.between(du, au) + 1 <= MAX_JOURS_COURBE;
        Map<LocalDate, BigDecimal> jours = tableauRepository.caParJour(du, au);
        Map<LocalDate, BigDecimal> joursPrec = tableauRepository.caParJour(duPrec, auPrec);

        List<String> libelles = new ArrayList<>();
        List<BigDecimal> ca;
        List<BigDecimal> precedent;
        if (parJour) {
            du.datesUntil(au.plusDays(1)).forEach(j -> libelles.add(j.format(JOUR)));
            ca = valeursParJour(jours, du, au);
            precedent = valeursParJour(joursPrec, duPrec, auPrec);
        } else {
            Map<YearMonth, BigDecimal> mois = cumulParMois(jours, du, au);
            mois.keySet().forEach(m -> libelles.add(libelleMois(m)));
            ca = new ArrayList<>(mois.values());
            precedent = new ArrayList<>(cumulParMois(joursPrec, duPrec, auPrec).values());
        }
        List<BigDecimal> aligne = new ArrayList<>();
        for (int i = 0; i < ca.size(); i++) {
            aligne.add(i < precedent.size() ? precedent.get(i) : null);
        }
        return new Courbe(parJour, libelles, ca, aligne, libelle(du, au), libelle(duPrec, auPrec));
    }

    private static List<BigDecimal> valeursParJour(Map<LocalDate, BigDecimal> jours, LocalDate du, LocalDate au) {
        return du.datesUntil(au.plusDays(1)).map(j -> jours.getOrDefault(j, BigDecimal.ZERO)).toList();
    }

    private static Map<YearMonth, BigDecimal> cumulParMois(Map<LocalDate, BigDecimal> jours, LocalDate du, LocalDate au) {
        Map<YearMonth, BigDecimal> resultat = new TreeMap<>();
        for (YearMonth m = YearMonth.from(du); !m.isAfter(YearMonth.from(au)); m = m.plusMonths(1)) {
            resultat.put(m, BigDecimal.ZERO);
        }
        jours.forEach((j, v) -> resultat.merge(YearMonth.from(j), v, BigDecimal::add));
        return resultat;
    }

    // ===================== Periode precedente =====================

    /**
     * Periode precedente « equivalente » :
     * <ul>
     *   <li>depuis le 1er janvier, sur plus d'un trimestre : memes dates l'annee precedente ;</li>
     *   <li>depuis le 1er d'un trimestre, sur plusieurs mois du trimestre : memes jours du trimestre precedent ;</li>
     *   <li>depuis le 1er d'un mois : decalee d'autant de mois que la periode en couvre
     *       (1er-28 nov. -> 1er-28 oct. ; octobre entier -> septembre entier) ;</li>
     *   <li>sinon : le meme nombre de jours, juste avant.</li>
     * </ul>
     */
    static LocalDate[] periodePrecedente(LocalDate du, LocalDate au) {
        if (du.getDayOfYear() == 1 && au.getYear() == du.getYear() && au.getMonthValue() > 3) {
            return new LocalDate[]{du.minusYears(1), au.minusYears(1)};
        }
        if (du.getDayOfMonth() == 1) {
            long mois = ChronoUnit.MONTHS.between(YearMonth.from(du), YearMonth.from(au)) + 1;
            boolean debutTrimestre = (du.getMonthValue() - 1) % 3 == 0;
            if (debutTrimestre && (mois == 2 || mois == 3)) {
                mois = 3;
            }
            // une fin de mois reste une fin de mois (30 sept. -> 31 août)
            LocalDate fin = au.equals(YearMonth.from(au).atEndOfMonth())
                    ? YearMonth.from(au).minusMonths(mois).atEndOfMonth()
                    : au.minusMonths(mois);
            return new LocalDate[]{du.minusMonths(mois), fin};
        }
        long jours = ChronoUnit.DAYS.between(du, au) + 1;
        return new LocalDate[]{du.minusDays(jours), au.minusDays(jours)};
    }

    /** Variation en % par rapport a la reference ; null si la reference est nulle ou negative. */
    static BigDecimal evolution(BigDecimal actuel, BigDecimal reference) {
        if (reference.signum() <= 0) {
            return null;
        }
        return actuel.subtract(reference).multiply(BigDecimal.valueOf(100)).divide(reference, 1, RoundingMode.HALF_UP);
    }

    // ===================== Libelles =====================

    /** « 1er–28 nov. 2026 », « 3 nov. – 2 déc. 2026 », « 15 déc. 2025 – 14 janv. 2026 ». */
    static String libelle(LocalDate du, LocalDate au) {
        String fin = jour(au) + " " + mois(au) + " " + au.getYear();
        if (du.equals(au)) {
            return fin;
        }
        if (YearMonth.from(du).equals(YearMonth.from(au))) {
            return jour(du) + "–" + fin;
        }
        return jour(du) + " " + mois(du) + (du.getYear() == au.getYear() ? "" : " " + du.getYear()) + " – " + fin;
    }

    private static String jour(LocalDate d) {
        return d.getDayOfMonth() == 1 ? "1er" : String.valueOf(d.getDayOfMonth());
    }

    private static String mois(LocalDate d) {
        return d.getMonth().getDisplayName(TextStyle.SHORT, FR);
    }

    private static String libelleMois(YearMonth m) {
        return m.getMonth().getDisplayName(TextStyle.SHORT, FR) + " " + String.valueOf(m.getYear()).substring(2);
    }
}
