package mg.working.harahara.repository;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.LignePaiementFournisseur;
import mg.working.harahara.dto.TotalPaiementFournisseur;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;

/**
 * Journal des paiements fournisseur (SQL direct). La liste, son nombre de lignes et les totaux
 * partagent le meme filtre : ils ne peuvent pas diverger.
 */
@Repository
@RequiredArgsConstructor
public class JournalPaiementFournisseurRepository {

    private static final String SOURCE = """
            FROM paiement_fournisseur p
            JOIN commande_achat c ON c.id = p.commande_id
            JOIN fournisseur f    ON f.id = c.fournisseur_id
            JOIN mode_paiement m  ON m.id = p.mode_paiement_id
            JOIN utilisateur u    ON u.id = p.saisi_par_id
            """;
    private static final String JOURNAL = SOURCE + """
            WHERE p.date_paiement BETWEEN :du AND :au
              AND (:mode IS NULL OR p.mode_paiement_id = :mode)
              AND (:fournisseur IS NULL OR c.fournisseur_id = :fournisseur)
              AND (lower(c.numero) LIKE :texte OR lower(f.nom) LIKE :texte OR lower(coalesce(p.reference, '')) LIKE :texte)
            """;
    private static final String COLONNES = """
            SELECT p.id, p.date_paiement, p.commande_id, c.numero, c.fournisseur_id, f.nom AS fournisseur,
                   m.libelle AS mode, m.icone, p.reference, p.montant, u.nom_complet, p.date_saisie,
                   p.annule, p.motif_annulation
            """;
    private static final String TRI = "ORDER BY p.date_paiement DESC, p.date_saisie DESC, p.id DESC\n";
    private static final RowMapper<LignePaiementFournisseur> LIGNE = (rs, i) -> new LignePaiementFournisseur(
            rs.getLong("id"), rs.getDate("date_paiement").toLocalDate(), rs.getLong("commande_id"),
            rs.getString("numero"), rs.getLong("fournisseur_id"), rs.getString("fournisseur"), rs.getString("mode"),
            rs.getString("icone"), rs.getString("reference"), rs.getBigDecimal("montant"), rs.getString("nom_complet"),
            rs.getTimestamp("date_saisie").toLocalDateTime(), rs.getBoolean("annule"), rs.getString("motif_annulation"));

    private final NamedParameterJdbcTemplate jdbc;

    /** Lignes du journal, les plus recentes d'abord, annulees comprises. */
    public List<LignePaiementFournisseur> lister(String texte, Short mode, Long fournisseur, FiltrePeriode periode,
                                                 int limite, long debut) {
        return jdbc.query(COLONNES + JOURNAL + TRI + "LIMIT :limite OFFSET :debut",
                parametres(texte, mode, fournisseur, periode).addValue("limite", limite).addValue("debut", debut), LIGNE);
    }

    /** Derniers paiements d'un fournisseur, annules compris (fiche fournisseur). */
    public List<LignePaiementFournisseur> derniersDuFournisseur(Long fournisseurId, int limite) {
        return jdbc.query(COLONNES + SOURCE + "WHERE c.fournisseur_id = :fournisseur\n" + TRI + "LIMIT :limite",
                new MapSqlParameterSource("fournisseur", fournisseurId).addValue("limite", limite), LIGNE);
    }

    public long compter(String texte, Short mode, Long fournisseur, FiltrePeriode periode) {
        Long nombre = jdbc.queryForObject("SELECT count(*) " + JOURNAL,
                parametres(texte, mode, fournisseur, periode), Long.class);
        return nombre == null ? 0 : nombre;
    }

    /** Paye par mode, lignes annulees exclues. */
    public List<TotalPaiementFournisseur> totaux(String texte, Short mode, Long fournisseur, FiltrePeriode periode) {
        return jdbc.query("SELECT m.libelle, m.icone, sum(p.montant) AS montant, count(*) AS nombre\n" + JOURNAL + """
                  AND NOT p.annule
                GROUP BY m.id, m.libelle, m.icone
                ORDER BY m.libelle
                """, parametres(texte, mode, fournisseur, periode),
                (rs, i) -> new TotalPaiementFournisseur(rs.getString("libelle"), rs.getString("icone"),
                        rs.getBigDecimal("montant"), rs.getLong("nombre")));
    }

    private static MapSqlParameterSource parametres(String texte, Short mode, Long fournisseur, FiltrePeriode periode) {
        return new MapSqlParameterSource()
                .addValue("texte", "%" + (texte == null ? "" : texte.trim().toLowerCase()) + "%")
                .addValue("mode", mode, Types.SMALLINT)
                .addValue("fournisseur", fournisseur, Types.BIGINT)
                .addValue("du", periode.debutRequete())
                .addValue("au", periode.finRequete());
    }
}
