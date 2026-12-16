package mg.working.harahara.service;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.pdf.PdfPTable;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Avoir;
import mg.working.harahara.entity.LigneAvoir;
import mg.working.harahara.entity.LigneVente;
import mg.working.harahara.entity.Paiement;
import mg.working.harahara.entity.Parametre;
import mg.working.harahara.entity.StatutVente;
import mg.working.harahara.entity.Vente;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.DocumentPdf.Colonne;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Documents PDF (OpenPDF) remis au client : facture d'une vente validee, avoir, recu de paiement.
 * La mise en page commune est dans DocumentPdf.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FactureService {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final VenteService venteService;
    private final AvoirService avoirService;
    private final PaiementService paiementService;
    private final ParametreService parametreService;

    // ===================== Facture =====================

    public byte[] genererPdf(Long venteId) {
        Vente vente = venteService.trouverAvecDetails(venteId);
        if (vente.getStatut() != StatutVente.VALIDEE) {
            throw new RegleMetierException("Seule une vente validée a une facture.");
        }
        Parametre societe = parametreService.obtenir();

        return DocumentPdf.generer("Facture " + vente.getNumero(), doc -> {
            DocumentPdf.entete(doc, societe, "FACTURE",
                    "N° " + vente.getNumero() + "   du " + vente.getDateVente().format(DATE),
                    "Facturé à", vente.getClient());
            doc.add(lignes(vente));
            doc.add(totaux(vente));
            DocumentPdf.montantEnLettres(doc, "Arrêtée la présente facture à la somme de : ", vente.getTotalTtc());
            DocumentPdf.paragraphe(doc, "Vendeur : " + vente.getVendeur().getNomComplet(), 8, DocumentPdf.GRIS, 10);
            DocumentPdf.mentions(doc, societe.getMentionsFacture());
        });
    }

    private PdfPTable lignes(Vente v) {
        String ht = v.isTvaApplicable() ? " HT" : "";
        PdfPTable t = DocumentPdf.tableau(
                new Colonne("Réf.", 12, false), new Colonne("Désignation", 30, false),
                new Colonne("Qté", 9, true), new Colonne("Unité", 14, false),
                new Colonne("P.U." + ht, 13, true), new Colonne("Remise", 8, true),
                new Colonne("Montant" + ht, 14, true));
        boolean grise = false;
        for (LigneVente l : v.getLignes()) {
            DocumentPdf.texte(t, l.getArticle().getReference(), grise);
            DocumentPdf.texte(t, l.getArticle().getDesignation(), grise);
            DocumentPdf.nombre(t, quantite(l.getQuantite()), grise);
            DocumentPdf.texte(t, unite(l), grise);
            DocumentPdf.nombre(t, DocumentPdf.ariary(l.getPrixCatalogueHt()), grise);
            DocumentPdf.nombre(t, l.getRemisePct().signum() == 0 ? "—" : quantite(l.getRemisePct()) + " %", grise);
            DocumentPdf.nombre(t, DocumentPdf.ariary(l.getMontantHt()), grise);
            grise = !grise;
        }
        return t;
    }

    private PdfPTable totaux(Vente v) {
        PdfPTable t = DocumentPdf.totaux();
        if (v.getTotalRemise().signum() > 0) {
            DocumentPdf.ligneTotal(t, v.isTvaApplicable() ? "Total brut HT" : "Total brut", v.getTotalBrutHt(), false);
            DocumentPdf.ligneTotal(t, "Remises", v.getTotalRemise().negate(), false);
        }
        totauxTva(t, v.getTauxTva(), v.getTotalHt(), v.getTotalTva(), v.getTotalTtc());
        return t;
    }

    // ===================== Avoir =====================

    public byte[] genererAvoir(Long avoirId) {
        Avoir avoir = avoirService.trouver(avoirId);
        Vente vente = avoir.getVente();
        Parametre societe = parametreService.obtenir();

        return DocumentPdf.generer("Avoir " + avoir.getNumero(), doc -> {
            DocumentPdf.entete(doc, societe, "AVOIR",
                    "N° " + avoir.getNumero() + "   du " + avoir.getDateAvoir().format(DATE),
                    "Client", vente.getClient());
            DocumentPdf.paragraphe(doc, "Avoir sur la facture N° " + vente.getNumero()
                    + " du " + vente.getDateVente().format(DATE), 10, null, 14);
            DocumentPdf.paragraphe(doc, "Motif : " + avoir.getMotif(), 9, null, 4);
            doc.add(lignes(avoir));
            PdfPTable totaux = DocumentPdf.totaux();
            totauxTva(totaux, avoir.getTauxTva(), avoir.getTotalHt(), avoir.getTotalTva(), avoir.getTotalTtc());
            doc.add(totaux);
            DocumentPdf.montantEnLettres(doc, "Arrêté le présent avoir à la somme de : ", avoir.getTotalTtc());
            DocumentPdf.paragraphe(doc, "Émis par : " + avoir.getSaisiPar().getNomComplet(), 8, DocumentPdf.GRIS, 10);
        });
    }

    /** Quantites dans l'unite facturee, au prix net de la facture (remise deja deduite). */
    private PdfPTable lignes(Avoir a) {
        String ht = a.getTauxTva().signum() > 0 ? " HT" : "";
        PdfPTable t = DocumentPdf.tableau(
                new Colonne("Réf.", 12, false), new Colonne("Désignation", 34, false),
                new Colonne("Qté", 9, true), new Colonne("Unité", 15, false),
                new Colonne("P.U. net" + ht, 15, true), new Colonne("Montant" + ht, 15, true));
        boolean grise = false;
        for (LigneAvoir la : a.getLignes()) {
            LigneVente l = la.getLigneVente();
            DocumentPdf.texte(t, l.getArticle().getReference(), grise);
            DocumentPdf.texte(t, l.getArticle().getDesignation(), grise);
            DocumentPdf.nombre(t, quantite(la.getQuantite()), grise);
            DocumentPdf.texte(t, unite(l), grise);
            DocumentPdf.nombre(t, DocumentPdf.ariary(l.getPrixUnitaireHt()), grise);
            DocumentPdf.nombre(t, DocumentPdf.ariary(la.getMontantHt()), grise);
            grise = !grise;
        }
        return t;
    }

    // ===================== Recu de paiement =====================

    /** Recu d'un paiement non annule. Pas de numero propre : il se refere a la facture. */
    public byte[] genererRecu(Long paiementId) {
        Paiement paiement = paiementService.trouver(paiementId);
        if (paiement.isAnnule()) {
            throw new RegleMetierException("Ce paiement est annulé : il n'a pas de reçu.");
        }
        Vente vente = paiement.getVente();
        Parametre societe = parametreService.obtenir();

        return DocumentPdf.generer("Reçu de paiement " + vente.getNumero(), doc -> {
            DocumentPdf.entete(doc, societe, "REÇU DE PAIEMENT", "Facture N° " + vente.getNumero(),
                    "Reçu de", vente.getClient());
            detail(doc, paiement);
            PdfPTable totaux = DocumentPdf.totaux(30);
            DocumentPdf.ligneTotal(totaux, "Montant reçu (Ariary)", paiement.getMontant(), true);
            // etat du jour : d'autres paiements ou avoirs ont pu suivre celui-ci
            DocumentPdf.ligneTotal(totaux, "Reste à payer au " + LocalDate.now().format(DATE), vente.getResteAPayer(), false);
            doc.add(totaux);
            DocumentPdf.montantEnLettres(doc, "Reçu la somme de : ", paiement.getMontant());
            DocumentPdf.paragraphe(doc, "Encaissé par : " + paiement.getSaisiPar().getNomComplet(), 8, DocumentPdf.GRIS, 10);
        });
    }

    private void detail(Document doc, Paiement p) throws DocumentException {
        PdfPTable t = DocumentPdf.tableau(
                new Colonne("Date", 18, false), new Colonne("Mode de paiement", 30, false),
                new Colonne("Référence", 32, false), new Colonne("Montant", 20, true));
        DocumentPdf.texte(t, p.getDatePaiement().format(DATE), false);
        DocumentPdf.texte(t, p.getMode().getLibelle(), false);
        DocumentPdf.texte(t, p.getReference() == null ? "—" : p.getReference(), false);
        DocumentPdf.nombre(t, DocumentPdf.ariary(p.getMontant()), false);
        doc.add(t);
    }

    // ===================== Outils =====================

    private static void totauxTva(PdfPTable t, BigDecimal taux, BigDecimal ht, BigDecimal tva, BigDecimal ttc) {
        if (taux != null && taux.signum() > 0) {
            DocumentPdf.ligneTotal(t, "Total HT", ht, false);
            DocumentPdf.ligneTotal(t, "TVA " + quantite(taux) + " %", tva, false);
            DocumentPdf.ligneTotal(t, "Total TTC (Ariary)", ttc, true);
        } else {
            // TVA 0 % : entreprise non assujettie, ni TVA ni mention HT / TTC sur le document
            DocumentPdf.ligneTotal(t, "Total (Ariary)", ttc, true);
        }
    }

    /** « Pièce », ou « Paquet de 100 » pour une ligne vendue au conditionnement. */
    private static String unite(LigneVente l) {
        String libelle = l.getUniteVente().getLibelle();
        return l.isConditionnee() ? libelle + " de " + quantite(l.getQuantiteParUnite()) : libelle;
    }

    private static String quantite(BigDecimal valeur) {
        return valeur.stripTrailingZeros().toPlainString();
    }
}
