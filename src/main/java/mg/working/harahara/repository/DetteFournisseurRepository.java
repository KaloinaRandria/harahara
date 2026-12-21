package mg.working.harahara.repository;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.DetteCommande;
import mg.working.harahara.dto.DetteFournisseur;
import mg.working.harahara.dto.SyntheseDettes;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

/**
 * Dettes fournisseurs en SQL direct : meme formule que SoldeFournisseur, pour toutes les listes,
 * la fiche fournisseur, le tableau de bord et l'alerte de plafond.
 * <ul>
 *   <li>une echeance par reception validee : date de reception + delai fige sur la commande ;</li>
 *   <li>TVA au taux fige sur le cumul HT, arrondie a l'Ariary : chaque reception recoit la difference ;</li>
 *   <li>paiements imputes a la plus ancienne echeance : retard = du echu - paye, s'il est positif ;</li>
 *   <li>commandes annulees exclues ; une avance sur une commande ne compense pas une autre commande.</li>
 * </ul>
 */
@Repository
@RequiredArgsConstructor
public class DetteFournisseurRepository {

    /** Une ligne par commande ayant au moins une reception validee. Parametres : :jour, :fin. */
    private static final String PAR_COMMANDE = """
            WITH recu AS (
                SELECT r.commande_id, r.id AS reception_id, r.date_reception,
                       sum(lr.quantite_recue * lc.prix_unitaire) AS ht
                FROM reception r
                JOIN ligne_reception lr      ON lr.reception_id = r.id
                JOIN ligne_commande_achat lc ON lc.id = lr.ligne_commande_id
                WHERE r.statut_id = 2
                GROUP BY r.commande_id, r.id, r.date_reception
            ), cumul AS (
                SELECT x.commande_id, x.reception_id, x.date_reception,
                       x.date_reception + c.delai_paiement_jours AS echeance,
                       c.montant_paye, c.taux_tva,
                       sum(x.ht) OVER (PARTITION BY x.commande_id ORDER BY x.date_reception, x.reception_id) AS ht_cumul
                FROM recu x
                JOIN commande_achat c ON c.id = x.commande_id
                WHERE c.statut_id <> 6
            ), echeances AS (
                SELECT cu.*, cu.ht_cumul + round(cu.ht_cumul * cu.taux_tva / 100, 0) AS ttc_cumul
                FROM cumul cu
            ), montants AS (
                SELECT e.*, e.ttc_cumul - coalesce(lag(e.ttc_cumul) OVER (PARTITION BY e.commande_id
                                                   ORDER BY e.date_reception, e.reception_id), 0) AS montant
                FROM echeances e
            ), commandes AS (
                SELECT m.commande_id, m.montant_paye AS paye,
                       max(m.ttc_cumul) AS du,
                       coalesce(sum(m.montant) FILTER (WHERE m.echeance < :jour), 0) AS echu,
                       coalesce(sum(m.montant) FILTER (WHERE m.echeance <= :fin), 0) AS du_a_fin,
                       min(m.echeance) FILTER (WHERE m.ttc_cumul > m.montant_paye) AS echeance
                FROM montants m
                GROUP BY m.commande_id, m.montant_paye
            )
            SELECT d.commande_id, c.numero, c.date_commande, c.fournisseur_id, d.du, d.paye,
                   greatest(d.du - d.paye, 0)                                        AS reste,
                   greatest(d.echu - d.paye, 0)                                      AS retard,
                   greatest(d.du_a_fin - d.paye, 0) - greatest(d.echu - d.paye, 0)   AS a_payer_periode,
                   d.echeance
            FROM commandes d
            JOIN commande_achat c ON c.id = d.commande_id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    /** Fournisseurs a qui il reste quelque chose a payer, les plus en retard d'abord. */
    public List<DetteFournisseur> parFournisseur(LocalDate jour) {
        return jdbc.query("""
                SELECT f.id, f.nom, f.telephone, f.plafond_credit,
                       sum(d.reste) AS reste, count(*) FILTER (WHERE d.reste > 0) AS commandes,
                       min(d.echeance) FILTER (WHERE d.reste > 0) AS echeance, sum(d.retard) AS retard
                FROM (""" + PAR_COMMANDE + """
                ) d
                JOIN fournisseur f ON f.id = d.fournisseur_id
                GROUP BY f.id, f.nom, f.telephone, f.plafond_credit
                HAVING sum(d.reste) > 0
                ORDER BY sum(d.retard) DESC, sum(d.reste) DESC, f.nom
                """, parametres(jour), (rs, i) -> new DetteFournisseur(rs.getLong("id"), rs.getString("nom"),
                rs.getString("telephone"), rs.getBigDecimal("plafond_credit"), rs.getBigDecimal("reste"),
                rs.getLong("commandes"), date(rs, "echeance"), rs.getBigDecimal("retard")));
    }

    /** Commandes non soldees d'un fournisseur, la plus ancienne echeance d'abord. */
    public List<DetteCommande> commandesNonSoldees(Long fournisseurId, LocalDate jour) {
        return jdbc.query("SELECT * FROM (" + PAR_COMMANDE + """
                ) d
                WHERE d.fournisseur_id = :fournisseur AND d.reste > 0
                ORDER BY d.echeance, d.numero
                """, parametres(jour).addValue("fournisseur", fournisseurId), (rs, i) -> new DetteCommande(
                rs.getLong("commande_id"), rs.getString("numero"), date(rs, "date_commande"), rs.getBigDecimal("du"),
                rs.getBigDecimal("paye"), rs.getBigDecimal("reste"), rs.getBigDecimal("retard"), date(rs, "echeance")));
    }

    /** Reste a payer d'un fournisseur (alerte de plafond). */
    public BigDecimal resteFournisseur(Long fournisseurId, LocalDate jour) {
        BigDecimal reste = jdbc.queryForObject("SELECT coalesce(sum(d.reste), 0) FROM (" + PAR_COMMANDE
                + ") d WHERE d.fournisseur_id = :fournisseur",
                parametres(jour).addValue("fournisseur", fournisseurId), BigDecimal.class);
        return reste == null ? BigDecimal.ZERO : reste;
    }

    /** Total des dettes, dont en retard, et ce qui arrive a echeance du jour au jour + 7 (tableau de bord). */
    public SyntheseDettes synthese(LocalDate jour) {
        return jdbc.queryForObject("""
                SELECT coalesce(sum(d.reste), 0) AS total, coalesce(sum(d.retard), 0) AS retard,
                       coalesce(sum(d.a_payer_periode), 0) AS semaine
                FROM (""" + PAR_COMMANDE + ") d", parametres(jour),
                (rs, i) -> new SyntheseDettes(rs.getBigDecimal("total"), rs.getBigDecimal("retard"),
                        rs.getBigDecimal("semaine")));
    }

    private static MapSqlParameterSource parametres(LocalDate jour) {
        return new MapSqlParameterSource()
                .addValue("jour", Date.valueOf(jour))
                .addValue("fin", Date.valueOf(jour.plusDays(7)));
    }

    private static LocalDate date(ResultSet rs, String colonne) throws SQLException {
        Date d = rs.getDate(colonne);
        return d == null ? null : d.toLocalDate();
    }
}
