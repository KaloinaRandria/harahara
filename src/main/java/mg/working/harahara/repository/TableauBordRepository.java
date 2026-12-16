package mg.working.harahara.repository;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.TableauAccueil.EcartMatiere;
import mg.working.harahara.dto.TableauAccueil.Fabricable;
import mg.working.harahara.dto.TableauAccueil.MargeArticle;
import mg.working.harahara.dto.TableauAccueil.Production;
import mg.working.harahara.dto.TableauAccueil.Synthese;
import mg.working.harahara.dto.TableauAccueil.ValeurStock;
import mg.working.harahara.entity.StatutFabrication;
import mg.working.harahara.entity.StatutVente;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Agregations du tableau de bord (SQL direct). Les marges utilisent les couts FIGES sur les factures,
 * les avoirs sont deduits a leur propre date. Quantites toujours en unites de stock (paquets convertis).
 */
@Repository
@RequiredArgsConstructor
public class TableauBordRepository {

    /** Ventes validees (+) et avoirs (-) entre deux dates : d, ca, cout. */
    private static final String VENTES_NETTES = """
            (SELECT date_vente AS d, total_ht AS ca, coalesce(cout_total, 0) AS cout
             FROM vente WHERE statut_id = :validee AND date_vente BETWEEN :du AND :au
             UNION ALL
             SELECT date_avoir, -total_ht, -cout_total FROM avoir WHERE date_avoir BETWEEN :du AND :au) x
            """;
    /** Ordres termines entre deux dates (date de validation de la cloture). */
    private static final String TERMINES = """
             o.statut_id = :termine AND o.date_cloture >= :du AND o.date_cloture < CAST(:au AS date) + 1
            """;

    private final NamedParameterJdbcTemplate jdbc;

    // ===================== Ventes =====================

    public Synthese synthese(LocalDate du, LocalDate au) {
        return jdbc.queryForObject("""
                SELECT v.*, a.*
                FROM (SELECT count(*) AS factures, coalesce(sum(total_ht), 0) AS ca, coalesce(sum(cout_total), 0) AS cout,
                             coalesce(sum(total_ttc), 0) AS ttc
                      FROM vente WHERE statut_id = :validee AND date_vente BETWEEN :du AND :au) v
                CROSS JOIN
                     (SELECT count(*) AS avoirs, coalesce(sum(total_ht), 0) AS avoirs_ht,
                             coalesce(sum(cout_total), 0) AS avoirs_cout, coalesce(sum(total_ttc), 0) AS avoirs_ttc
                      FROM avoir WHERE date_avoir BETWEEN :du AND :au) a
                """, parametres(du, au), (rs, i) -> new Synthese(
                rs.getLong("factures"), rs.getBigDecimal("ca"), rs.getBigDecimal("cout"), rs.getBigDecimal("ttc"),
                rs.getLong("avoirs"), rs.getBigDecimal("avoirs_ht"), rs.getBigDecimal("avoirs_cout"),
                rs.getBigDecimal("avoirs_ttc")));
    }

    /** CA net par jour ; les jours sans vente ni avoir sont absents. */
    public Map<LocalDate, BigDecimal> caParJour(LocalDate du, LocalDate au) {
        Map<LocalDate, BigDecimal> resultat = new HashMap<>();
        jdbc.query("SELECT x.d, sum(x.ca) AS ca FROM " + VENTES_NETTES + " GROUP BY x.d", parametres(du, au),
                rs -> {
                    resultat.put(rs.getDate("d").toLocalDate(), rs.getBigDecimal("ca"));
                });
        return resultat;
    }

    /** [CA net, marge nette] par mois ; les mois sans vente sont absents. */
    public Map<YearMonth, BigDecimal[]> ventesParMois(LocalDate du, LocalDate au) {
        Map<YearMonth, BigDecimal[]> resultat = new HashMap<>();
        jdbc.query("SELECT to_char(x.d, 'YYYY-MM') AS mois, sum(x.ca) AS ca, sum(x.ca - x.cout) AS marge FROM "
                + VENTES_NETTES + " GROUP BY 1", parametres(du, au), rs -> {
            resultat.put(YearMonth.parse(rs.getString("mois")),
                    new BigDecimal[]{rs.getBigDecimal("ca"), rs.getBigDecimal("marge")});
        });
        return resultat;
    }

    /** Articles qui rapportent le plus, par marge decroissante. */
    public List<MargeArticle> margesParArticle(LocalDate du, LocalDate au, int limite) {
        return jdbc.query("""
                SELECT a.reference, a.designation, u.libelle AS unite,
                       sum(x.qte) AS qte, sum(x.ca) AS ca, sum(x.cout) AS cout
                FROM (
                    SELECT lv.article_id, lv.quantite * lv.quantite_par_unite AS qte, lv.montant_ht AS ca,
                           lv.quantite * lv.quantite_par_unite * coalesce(lv.cout_unitaire, 0) AS cout
                    FROM ligne_vente lv JOIN vente v ON v.id = lv.vente_id
                    WHERE v.statut_id = :validee AND v.date_vente BETWEEN :du AND :au
                    UNION ALL
                    SELECT lv.article_id, -la.quantite * lv.quantite_par_unite, -la.montant_ht,
                           -la.quantite * lv.quantite_par_unite * coalesce(lv.cout_unitaire, 0)
                    FROM ligne_avoir la
                    JOIN ligne_vente lv ON lv.id = la.ligne_vente_id
                    JOIN avoir av       ON av.id = la.avoir_id
                    WHERE av.date_avoir BETWEEN :du AND :au
                ) x
                JOIN article a ON a.id = x.article_id
                JOIN unite u   ON u.id = a.unite_id
                GROUP BY a.id, a.reference, a.designation, u.libelle
                ORDER BY sum(x.ca) - sum(x.cout) DESC, a.reference
                LIMIT :limite
                """, parametres(du, au).addValue("limite", limite), (rs, i) -> new MargeArticle(
                rs.getString("reference"), rs.getString("designation"), rs.getBigDecimal("qte"), rs.getString("unite"),
                rs.getBigDecimal("ca"), rs.getBigDecimal("cout").setScale(2, RoundingMode.HALF_UP)));
    }

    // ===================== Fabrication =====================

    public Production production(LocalDate du, LocalDate au) {
        return jdbc.queryForObject("""
                SELECT count(*) AS ordres, coalesce(sum(o.quantite_bonne), 0) AS bonnes,
                       coalesce(sum(o.quantite_ratee), 0) AS ratees
                FROM ordre_fabrication o WHERE""" + TERMINES, parametres(du, au),
                (rs, i) -> new Production(rs.getLong("ordres"), rs.getBigDecimal("bonnes"), rs.getBigDecimal("ratees")));
    }

    /** [pieces bonnes, pieces ratees] par mois ; les mois sans production sont absents. */
    public Map<YearMonth, BigDecimal[]> productionParMois(LocalDate du, LocalDate au) {
        Map<YearMonth, BigDecimal[]> resultat = new HashMap<>();
        jdbc.query("""
                SELECT to_char(o.date_cloture, 'YYYY-MM') AS mois, sum(o.quantite_bonne) AS bonnes,
                       sum(o.quantite_ratee) AS ratees
                FROM ordre_fabrication o WHERE""" + TERMINES + " GROUP BY 1", parametres(du, au), rs -> {
            resultat.put(YearMonth.parse(rs.getString("mois")),
                    new BigDecimal[]{rs.getBigDecimal("bonnes"), rs.getBigDecimal("ratees")});
        });
        return resultat;
    }

    /** Ecarts de matiere des ordres termines : (remise - rendue) - recette x (bonnes + ratees), les plus couteux d'abord. */
    public List<EcartMatiere> ecartsMatiere(LocalDate du, LocalDate au) {
        return jdbc.query("""
                SELECT a.reference, a.designation, u.libelle AS unite, sum(e.ecart) AS ecart, sum(e.ecart * e.cout) AS valeur
                FROM (SELECT l.article_id, coalesce(l.cout_unitaire, 0) AS cout,
                             l.quantite_remise - l.quantite_rendue
                                 - l.quantite_par_unite * (o.quantite_bonne + o.quantite_ratee) AS ecart
                      FROM ligne_ordre_fabrication l JOIN ordre_fabrication o ON o.id = l.ordre_id
                      WHERE""" + TERMINES + """
                ) e
                JOIN article a ON a.id = e.article_id
                JOIN unite u   ON u.id = a.unite_id
                WHERE e.ecart <> 0
                GROUP BY a.id, a.reference, a.designation, u.libelle
                ORDER BY sum(e.ecart * e.cout) DESC, a.reference
                """, parametres(du, au), (rs, i) -> new EcartMatiere(rs.getString("reference"),
                rs.getString("designation"), rs.getBigDecimal("ecart"), rs.getString("unite"),
                rs.getBigDecimal("valeur").setScale(2, RoundingMode.HALF_UP)));
    }

    /** Matieres remises, au CMUP fige, dont la cloture n'est pas encore validee : sorties du stock, pas encore consommees. */
    public BigDecimal valeurMatieresChezOuvriers() {
        return jdbc.queryForObject("""
                SELECT coalesce(sum(l.quantite_remise * l.cout_unitaire), 0)
                FROM ligne_ordre_fabrication l JOIN ordre_fabrication o ON o.id = l.ordre_id
                WHERE o.statut_id IN (:chezOuvrier)
                """, chezOuvrier(), BigDecimal.class);
    }

    public long ordresChezOuvriers() {
        Long nombre = jdbc.queryForObject("SELECT count(*) FROM ordre_fabrication WHERE statut_id IN (:chezOuvrier)",
                chezOuvrier(), Long.class);
        return nombre == null ? 0 : nombre;
    }

    /** Pieces realisables par produit ayant une nomenclature ; la matiere la plus juste fixe la limite. */
    public List<Fabricable> fabricables() {
        return jdbc.query("""
                SELECT * FROM (
                    SELECT DISTINCT ON (p.id) p.reference, p.designation, coalesce(sp.quantite, 0) AS en_stock,
                           floor(coalesce(sm.quantite, 0) / ln.quantite) AS possible,
                           m.designation AS matiere, coalesce(sm.quantite, 0) AS matiere_en_stock, u.libelle AS unite
                    FROM nomenclature n
                    JOIN article p             ON p.id = n.article_id AND p.actif
                    JOIN ligne_nomenclature ln ON ln.nomenclature_id = n.id
                    JOIN article m             ON m.id = ln.article_id
                    JOIN unite u               ON u.id = m.unite_id
                    LEFT JOIN stock sm         ON sm.article_id = m.id
                    LEFT JOIN stock sp         ON sp.article_id = p.id
                    ORDER BY p.id, coalesce(sm.quantite, 0) / ln.quantite, m.reference
                ) f ORDER BY f.possible, f.reference
                """, (rs, i) -> new Fabricable(rs.getString("reference"), rs.getString("designation"),
                rs.getBigDecimal("en_stock"), rs.getBigDecimal("possible"), rs.getString("matiere"),
                rs.getBigDecimal("matiere_en_stock"), rs.getString("unite")));
    }

    // ===================== Stock =====================

    /** Valeur au CMUP par type d'article (tous les types, meme a 0). */
    public List<ValeurStock> valeurStockParType() {
        return jdbc.query("""
                SELECT t.libelle, coalesce(sum(s.quantite * s.cmup), 0) AS valeur
                FROM type_article t
                LEFT JOIN article a ON a.type_article_id = t.id
                LEFT JOIN stock s   ON s.article_id = a.id
                GROUP BY t.id, t.libelle ORDER BY t.id
                """, (rs, i) -> new ValeurStock(rs.getString("libelle"), rs.getBigDecimal("valeur")));
    }

    private static MapSqlParameterSource parametres(LocalDate du, LocalDate au) {
        return new MapSqlParameterSource("du", du).addValue("au", au)
                .addValue("validee", StatutVente.VALIDEE.getId())
                .addValue("termine", StatutFabrication.TERMINE.getId());
    }

    private static MapSqlParameterSource chezOuvrier() {
        return new MapSqlParameterSource("chezOuvrier",
                List.of(StatutFabrication.EN_COURS.getId(), StatutFabrication.CLOTURE_A_VALIDER.getId()));
    }
}
