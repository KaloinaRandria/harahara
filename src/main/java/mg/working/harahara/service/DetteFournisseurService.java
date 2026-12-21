package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.DetteCommande;
import mg.working.harahara.dto.DetteFournisseur;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.LignePaiementFournisseur;
import mg.working.harahara.dto.SyntheseDettes;
import mg.working.harahara.dto.TotalPaiementFournisseur;
import mg.working.harahara.repository.DetteFournisseurRepository;
import mg.working.harahara.repository.JournalPaiementFournisseurRepository;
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
import java.time.LocalDate;
import java.util.List;

/**
 * Suivi des dettes fournisseurs (module 6, phase 3) : dettes par fournisseur, commandes non soldees,
 * synthese du tableau de bord, journal des paiements fournisseur et son export Excel.
 * Toutes les formules passent par DetteFournisseurRepository (meme calcul que SoldeFournisseur).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DetteFournisseurService {

    private final DetteFournisseurRepository detteRepository;
    private final JournalPaiementFournisseurRepository journalRepository;

    public List<DetteFournisseur> dettes() {
        return detteRepository.parFournisseur(LocalDate.now());
    }

    public List<DetteCommande> commandesNonSoldees(Long fournisseurId) {
        return detteRepository.commandesNonSoldees(fournisseurId, LocalDate.now());
    }

    public SyntheseDettes synthese() {
        return detteRepository.synthese(LocalDate.now());
    }

    public Page<LignePaiementFournisseur> journal(String texte, Short mode, Long fournisseur, FiltrePeriode periode,
                                                  Pageable pageable) {
        return new PageImpl<>(
                journalRepository.lister(texte, mode, fournisseur, periode, pageable.getPageSize(), pageable.getOffset()),
                pageable, journalRepository.compter(texte, mode, fournisseur, periode));
    }

    public List<TotalPaiementFournisseur> totaux(String texte, Short mode, Long fournisseur, FiltrePeriode periode) {
        return journalRepository.totaux(texte, mode, fournisseur, periode);
    }

    public List<LignePaiementFournisseur> derniersPaiements(Long fournisseurId) {
        return journalRepository.derniersDuFournisseur(fournisseurId, 10);
    }

    /** Classeur : toutes les lignes du filtre (feuille Journal) et les totaux par mode (feuille Totaux). */
    public byte[] exporter(String texte, Short mode, Long fournisseur, FiltrePeriode periode) {
        List<LignePaiementFournisseur> lignes = journalRepository.lister(texte, mode, fournisseur, periode, Integer.MAX_VALUE, 0);
        List<TotalPaiementFournisseur> totaux = totaux(texte, mode, fournisseur, periode);
        TotalPaiementFournisseur total = TotalPaiementFournisseur.somme(totaux);
        try (Workbook classeur = new XSSFWorkbook(); ByteArrayOutputStream sortie = new ByteArrayOutputStream()) {
            Styles styles = new Styles(classeur);

            // un montant annule a sa propre colonne : la somme des autres reste juste
            Sheet journal = feuille(classeur, styles, "Journal",
                    new String[]{"Date", "Commande", "Fournisseur", "Mode", "Référence", "Payé (MGA)",
                            "Annulé (MGA)", "Motif d'annulation", "Saisi par", "Saisi le"},
                    new int[]{12, 15, 30, 20, 24, 17, 17, 32, 24, 17});
            int r = 1;
            for (LignePaiementFournisseur l : lignes) {
                Row ligne = journal.createRow(r++);
                Cell date = ligne.createCell(0);
                date.setCellValue(l.date());
                date.setCellStyle(styles.date);
                texte(ligne, 1, l.commande());
                texte(ligne, 2, l.fournisseur());
                texte(ligne, 3, l.mode());
                texte(ligne, 4, l.reference());
                montant(ligne, l.annule() ? 6 : 5, l.montant(), styles.montant);
                texte(ligne, 7, l.motifAnnulation());
                texte(ligne, 8, l.saisiPar());
                Cell saisie = ligne.createCell(9);
                saisie.setCellValue(l.dateSaisie());
                saisie.setCellStyle(styles.dateHeure);
            }
            Row pied = journal.createRow(r);
            titre(pied, 0, "Total", styles);
            montant(pied, 5, total.montant(), styles.montantTotal);

            Sheet parMode = feuille(classeur, styles, "Totaux par mode",
                    new String[]{"Mode", "Paiements", "Payé (MGA)"}, new int[]{24, 12, 18});
            r = 1;
            for (TotalPaiementFournisseur t : totaux) {
                Row ligne = parMode.createRow(r++);
                texte(ligne, 0, t.mode());
                ligne.createCell(1).setCellValue(t.nombre());
                montant(ligne, 2, t.montant(), styles.montant);
            }
            Row ligneTotal = parMode.createRow(r);
            titre(ligneTotal, 0, total.mode(), styles);
            ligneTotal.createCell(1).setCellValue(total.nombre());
            montant(ligneTotal, 2, total.montant(), styles.montantTotal);
            texte(parMode.createRow(r + 2), 0, "Période : " + periode.getDescription() + ". Lignes annulées exclues des totaux.");

            classeur.write(sortie);
            return sortie.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Impossible de générer l'export des paiements fournisseur", e);
        }
    }

    // ===================== Outils Excel (comme EncaissementService) =====================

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
