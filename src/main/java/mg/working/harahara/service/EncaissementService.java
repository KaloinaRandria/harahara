package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.LigneEncaissement;
import mg.working.harahara.dto.TotalEncaissement;
import mg.working.harahara.repository.EncaissementRepository;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;

/** Journal des encaissements (paiements et remboursements) : liste, totaux par mode et export Excel. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EncaissementService {

    private final EncaissementRepository encaissementRepository;

    public Page<LigneEncaissement> rechercher(String texte, Short mode, FiltrePeriode periode, Pageable pageable) {
        return new PageImpl<>(
                encaissementRepository.lister(texte, mode, periode, pageable.getPageSize(), pageable.getOffset()),
                pageable, encaissementRepository.compter(texte, mode, periode));
    }

    public List<LigneEncaissement> derniersDuClient(Long clientId) {
        return encaissementRepository.derniersDuClient(clientId, 10);
    }

    public List<TotalEncaissement> totaux(String texte, Short mode, FiltrePeriode periode) {
        return encaissementRepository.totaux(texte, mode, periode);
    }

    /** Classeur : toutes les lignes du filtre (feuille Journal) et les totaux par mode (feuille Totaux). */
    public byte[] exporter(String texte, Short mode, FiltrePeriode periode) {
        List<LigneEncaissement> lignes = encaissementRepository.lister(texte, mode, periode, Integer.MAX_VALUE, 0);
        List<TotalEncaissement> totaux = totaux(texte, mode, periode);
        TotalEncaissement total = TotalEncaissement.somme(totaux);
        try (Workbook classeur = new XSSFWorkbook(); ByteArrayOutputStream sortie = new ByteArrayOutputStream()) {
            Styles styles = new Styles(classeur);

            // un montant annule a sa propre colonne : la somme des autres reste juste
            Sheet journal = feuille(classeur, styles, "Journal",
                    new String[]{"Date", "Type", "Facture", "Client", "Mode", "Référence", "Encaissé (MGA)",
                            "Remboursé (MGA)", "Annulé (MGA)", "Motif d'annulation", "Saisi par", "Saisi le"},
                    new int[]{12, 15, 15, 30, 20, 22, 17, 17, 17, 32, 24, 17});
            int r = 1;
            for (LigneEncaissement l : lignes) {
                Row ligne = journal.createRow(r++);
                Cell date = ligne.createCell(0);
                date.setCellValue(l.date());
                date.setCellStyle(styles.date);
                texte(ligne, 1, l.type());
                texte(ligne, 2, l.facture());
                texte(ligne, 3, l.client());
                texte(ligne, 4, l.mode());
                texte(ligne, 5, l.reference());
                montant(ligne, l.annule() ? 8 : l.remboursement() ? 7 : 6, l.montant(), styles.montant);
                texte(ligne, 9, l.motifAnnulation());
                texte(ligne, 10, l.saisiPar());
                Cell saisie = ligne.createCell(11);
                saisie.setCellValue(l.dateSaisie());
                saisie.setCellStyle(styles.dateHeure);
            }
            Row pied = journal.createRow(r);
            titre(pied, 0, "Total", styles);
            montant(pied, 6, total.encaisse(), styles.montantTotal);
            montant(pied, 7, total.rembourse(), styles.montantTotal);

            Sheet parMode = feuille(classeur, styles, "Totaux par mode",
                    new String[]{"Mode", "Encaissé (MGA)", "Remboursé (MGA)", "Net (MGA)"}, new int[]{24, 18, 18, 18});
            r = 1;
            for (TotalEncaissement t : totaux) {
                Row ligne = parMode.createRow(r++);
                texte(ligne, 0, t.mode());
                montants(ligne, t, styles.montant);
            }
            Row ligneTotal = parMode.createRow(r);
            titre(ligneTotal, 0, total.mode(), styles);
            montants(ligneTotal, total, styles.montantTotal);
            texte(parMode.createRow(r + 2), 0, "Période : " + periode.getDescription() + ". Lignes annulées exclues des totaux.");

            classeur.write(sortie);
            return sortie.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Impossible de générer l'export des encaissements", e);
        }
    }

    // ===================== Outils Excel =====================

    private static Sheet feuille(Workbook classeur, Styles styles, String nom, String[] titres, int[] largeurs) {
        Sheet feuille = classeur.createSheet(nom);
        Row entete = feuille.createRow(0);
        for (int i = 0; i < titres.length; i++) {
            titre(entete, i, titres[i], styles);
            // largeurs fixes : autoSizeColumn a besoin de polices absentes des images Docker
            feuille.setColumnWidth(i, largeurs[i] * 256);
        }
        feuille.createFreezePane(0, 1);
        return feuille;
    }

    private static void titre(Row ligne, int colonne, String valeur, Styles styles) {
        Cell c = ligne.createCell(colonne);
        c.setCellValue(valeur);
        c.setCellStyle(styles.gras);
    }

    private static void texte(Row ligne, int colonne, String valeur) {
        if (valeur != null) {
            ligne.createCell(colonne).setCellValue(valeur);
        }
    }

    private static void montant(Row ligne, int colonne, BigDecimal valeur, CellStyle style) {
        Cell c = ligne.createCell(colonne);
        c.setCellValue(valeur.doubleValue());
        c.setCellStyle(style);
    }

    private static void montants(Row ligne, TotalEncaissement t, CellStyle style) {
        montant(ligne, 1, t.encaisse(), style);
        montant(ligne, 2, t.rembourse(), style);
        montant(ligne, 3, t.net(), style);
    }

    private static final class Styles {
        private final CellStyle gras;
        private final CellStyle date;
        private final CellStyle dateHeure;
        private final CellStyle montant;
        private final CellStyle montantTotal;

        private Styles(Workbook classeur) {
            Font police = classeur.createFont();
            police.setBold(true);
            gras = classeur.createCellStyle();
            gras.setFont(police);
            date = format(classeur, "dd/mm/yyyy");
            dateHeure = format(classeur, "dd/mm/yyyy hh:mm");
            montant = format(classeur, "#,##0.00");
            montantTotal = format(classeur, "#,##0.00");
            montantTotal.setFont(police);
        }

        private static CellStyle format(Workbook classeur, String format) {
            CellStyle style = classeur.createCellStyle();
            style.setDataFormat(classeur.createDataFormat().getFormat(format));
            return style;
        }
    }
}
