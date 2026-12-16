package mg.working.harahara.repository;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.LigneEncaissement;
import mg.working.harahara.dto.TotalEncaissement;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;

/**
 * Journal des encaissements : paiements et remboursements reunis (SQL direct, deux tables en une liste).
 * La liste, son nombre de lignes et les totaux partagent le meme filtre : ils ne peuvent pas diverger.
 */
@Repository
@RequiredArgsConstructor
public class EncaissementRepository {

    private static final String OPERATIONS = """
            FROM (
                SELECT id, FALSE AS remboursement, date_paiement AS date_operation, vente_id, mode_paiement_id,
                       reference, montant, saisi_par_id, date_saisie, annule, motif_annulation
                FROM paiement
                UNION ALL
                SELECT id, TRUE, date_remboursement, vente_id, mode_paiement_id,
                       reference, montant, saisi_par_id, date_saisie, annule, motif_annulation
                FROM remboursement
            ) e
            JOIN vente v         ON v.id = e.vente_id
            JOIN client c        ON c.id = v.client_id
            JOIN mode_paiement m ON m.id = e.mode_paiement_id
            JOIN utilisateur u   ON u.id = e.saisi_par_id
            """;
    private static final String JOURNAL = OPERATIONS + """
            WHERE e.date_operation BETWEEN :du AND :au
              AND (:mode IS NULL OR e.mode_paiement_id = :mode)
              AND (lower(v.numero) LIKE :texte OR lower(c.nom) LIKE :texte OR lower(coalesce(e.reference, '')) LIKE :texte)
            """;

    private static final String COLONNES = """
            SELECT e.*, v.numero, c.nom AS client, m.libelle AS mode, m.icone, u.nom_complet
            """;
    private static final String TRI = """
            ORDER BY e.date_operation DESC, e.date_saisie DESC, e.remboursement DESC, e.id DESC
            """;
    private static final RowMapper<LigneEncaissement> LIGNE = (rs, i) -> new LigneEncaissement(
            rs.getLong("id"), rs.getBoolean("remboursement"), rs.getDate("date_operation").toLocalDate(),
            rs.getLong("vente_id"), rs.getString("numero"), rs.getString("client"), rs.getString("mode"),
            rs.getString("icone"), rs.getString("reference"), rs.getBigDecimal("montant"), rs.getString("nom_complet"),
            rs.getTimestamp("date_saisie").toLocalDateTime(), rs.getBoolean("annule"), rs.getString("motif_annulation"));

    private final NamedParameterJdbcTemplate jdbc;

    /** Lignes du journal, les plus recentes d'abord, annulees comprises. */
    public List<LigneEncaissement> lister(String texte, Short mode, FiltrePeriode periode, int limite, long debut) {
        return jdbc.query(COLONNES + JOURNAL + TRI + "LIMIT :limite OFFSET :debut",
                parametres(texte, mode, periode).addValue("limite", limite).addValue("debut", debut), LIGNE);
    }

    /** Derniers paiements et remboursements d'un client, annules compris (fiche client). */
    public List<LigneEncaissement> derniersDuClient(Long clientId, int limite) {
        return jdbc.query(COLONNES + OPERATIONS + "WHERE v.client_id = :client\n" + TRI + "LIMIT :limite",
                new MapSqlParameterSource("client", clientId).addValue("limite", limite), LIGNE);
    }

    public long compter(String texte, Short mode, FiltrePeriode periode) {
        Long nombre = jdbc.queryForObject("SELECT count(*) " + JOURNAL, parametres(texte, mode, periode), Long.class);
        return nombre == null ? 0 : nombre;
    }

    /** Encaisse et rembourse par mode, lignes annulees exclues. */
    public List<TotalEncaissement> totaux(String texte, Short mode, FiltrePeriode periode) {
        return jdbc.query("""
                SELECT m.libelle, m.icone,
                       coalesce(sum(e.montant) FILTER (WHERE NOT e.remboursement), 0) AS encaisse,
                       coalesce(sum(e.montant) FILTER (WHERE e.remboursement), 0)     AS rembourse
                """ + JOURNAL + """
                  AND NOT e.annule
                GROUP BY m.id, m.libelle, m.icone
                ORDER BY m.libelle
                """,
                parametres(texte, mode, periode),
                (rs, i) -> new TotalEncaissement(rs.getString("libelle"), rs.getString("icone"),
                        rs.getBigDecimal("encaisse"), rs.getBigDecimal("rembourse")));
    }

    private static MapSqlParameterSource parametres(String texte, Short mode, FiltrePeriode periode) {
        return new MapSqlParameterSource()
                .addValue("texte", "%" + (texte == null ? "" : texte.trim().toLowerCase()) + "%")
                .addValue("mode", mode, Types.SMALLINT)
                .addValue("du", periode.debutRequete())
                .addValue("au", periode.finRequete());
    }
}
