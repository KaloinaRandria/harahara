package mg.working.harahara.service;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import mg.working.harahara.entity.Client;
import mg.working.harahara.entity.Parametre;
import mg.working.harahara.entity.TypeClient;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Mise en page commune des documents remis au client (facture, avoir, recu) : en-tete societe,
 * cadre client, tableaux, totaux, montant en lettres. Le contenu est dans FactureService.
 */
final class DocumentPdf {

    static final Color GRIS = new Color(100, 116, 139);
    private static final Color FOND_ENTETE = new Color(30, 41, 59);
    private static final Color FOND_CLAIR = new Color(241, 245, 249);

    /** Blocs a ajouter au document ouvert. */
    @FunctionalInterface
    interface Contenu {
        void ecrire(Document doc) throws DocumentException;
    }

    /** Colonne d'un tableau : titre, largeur relative, alignee a droite (nombres) ou a gauche. */
    record Colonne(String titre, float largeur, boolean nombre) {
    }

    private DocumentPdf() {
    }

    static byte[] generer(String titre, Contenu contenu) {
        ByteArrayOutputStream sortie = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 40, 40, 40, 40);
        try {
            PdfWriter.getInstance(doc, sortie);
            doc.addTitle(titre);
            doc.open();
            contenu.ecrire(doc);
            doc.close();
        } catch (DocumentException e) {
            throw new IllegalStateException("Impossible de générer le document " + titre, e);
        }
        return sortie.toByteArray();
    }

    /** Societe a gauche, titre du document a droite, puis cadre du client. */
    static void entete(Document doc, Parametre s, String titreDocument, String sousTitre,
                       String libelleClient, Client c) throws DocumentException {
        PdfPTable t = new PdfPTable(new float[]{55, 45});
        t.setWidthPercentage(100);

        PdfPCell gauche = cellule();
        gauche.addElement(new Paragraph(s.getRaisonSociale(), police(16, Font.BOLD, FOND_ENTETE)));
        ajouterSi(gauche, s.getAdresse());
        ajouterSi(gauche, joindre(s.getTelephone(), s.getEmail()));
        ajouterSi(gauche, joindre(prefixe("NIF ", s.getNif()), prefixe("STAT ", s.getStat())));
        ajouterSi(gauche, prefixe("RCS ", s.getRcs()));
        t.addCell(gauche);

        PdfPCell droite = cellule();
        Paragraph titre = new Paragraph(titreDocument, police(20, Font.BOLD, FOND_ENTETE));
        titre.setAlignment(Element.ALIGN_RIGHT);
        droite.addElement(titre);
        Paragraph num = new Paragraph(sousTitre, police(10, Font.BOLD, null));
        num.setAlignment(Element.ALIGN_RIGHT);
        droite.addElement(num);
        t.addCell(droite);
        doc.add(t);

        PdfPTable cadre = new PdfPTable(new float[]{55, 45});
        cadre.setWidthPercentage(100);
        cadre.setSpacingBefore(14);
        cadre.addCell(cellule());
        PdfPCell client = new PdfPCell();
        client.setBorderColor(GRIS);
        client.setPadding(8);
        client.addElement(new Paragraph(libelleClient, police(8, Font.NORMAL, GRIS)));
        client.addElement(new Paragraph(c.getNom(), police(11, Font.BOLD, null)));
        ajouterSi(client, c.getAdresse());
        ajouterSi(client, c.getTelephone());
        if (c.getType() == TypeClient.PROFESSIONNEL) {
            ajouterSi(client, joindre(prefixe("NIF ", c.getNif()), prefixe("STAT ", c.getStat())));
        }
        cadre.addCell(client);
        doc.add(cadre);
    }

    /** Tableau avec ligne de titres, repetee sur chaque page. */
    static PdfPTable tableau(Colonne... colonnes) {
        float[] largeurs = new float[colonnes.length];
        for (int i = 0; i < colonnes.length; i++) {
            largeurs[i] = colonnes[i].largeur();
        }
        PdfPTable t = new PdfPTable(largeurs);
        t.setWidthPercentage(100);
        t.setSpacingBefore(16);
        t.setHeaderRows(1);
        for (Colonne c : colonnes) {
            PdfPCell h = new PdfPCell(new Phrase(c.titre(), police(9, Font.BOLD, Color.WHITE)));
            h.setBackgroundColor(FOND_ENTETE);
            h.setPadding(5);
            h.setBorderColor(FOND_ENTETE);
            h.setHorizontalAlignment(c.nombre() ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
            t.addCell(h);
        }
        return t;
    }

    static void texte(PdfPTable t, String valeur, boolean grise) {
        t.addCell(valeur(valeur, grise, Element.ALIGN_LEFT));
    }

    static void nombre(PdfPTable t, String valeur, boolean grise) {
        t.addCell(valeur(valeur, grise, Element.ALIGN_RIGHT));
    }

    static PdfPTable totaux() {
        return totaux(22);
    }

    /** Largeur (en %) de la colonne des libelles, a elargir s'ils sont longs. */
    static PdfPTable totaux(float largeurLibelle) {
        PdfPTable t = new PdfPTable(new float[]{82 - largeurLibelle, largeurLibelle, 18});
        t.setWidthPercentage(100);
        t.setSpacingBefore(8);
        return t;
    }

    static void ligneTotal(PdfPTable t, String libelle, BigDecimal montant, boolean principal) {
        t.addCell(cellule());
        Font f = police(principal ? 11 : 9, principal ? Font.BOLD : Font.NORMAL, principal ? Color.WHITE : null);
        PdfPCell l = new PdfPCell(new Phrase(libelle, f));
        PdfPCell m = new PdfPCell(new Phrase(ariary(montant), f));
        for (PdfPCell c : new PdfPCell[]{l, m}) {
            c.setBorder(Rectangle.NO_BORDER);
            c.setPadding(4);
            if (principal) {
                c.setBackgroundColor(FOND_ENTETE);
            }
        }
        m.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.addCell(l);
        t.addCell(m);
    }

    /** « introduction » suivie du montant en toutes lettres. */
    static void montantEnLettres(Document doc, String introduction, BigDecimal valeur) throws DocumentException {
        Paragraph lettres = new Paragraph();
        lettres.setSpacingBefore(14);
        lettres.add(new Chunk(introduction, police(9, Font.NORMAL, null)));
        String montant = MontantEnLettres.ecrire(valeur);
        lettres.add(new Chunk(Character.toUpperCase(montant.charAt(0)) + montant.substring(1) + " Ariary",
                police(9, Font.BOLD, null)));
        doc.add(lettres);
    }

    static void paragraphe(Document doc, String texte, float taille, Color couleur, float espaceAvant)
            throws DocumentException {
        Paragraph p = new Paragraph(texte, police(taille, Font.NORMAL, couleur));
        p.setSpacingBefore(espaceAvant);
        doc.add(p);
    }

    static void mentions(Document doc, String texte) throws DocumentException {
        if (texte != null) {
            Paragraph mentions = new Paragraph(texte, police(8, Font.ITALIC, GRIS));
            mentions.setSpacingBefore(20);
            mentions.setAlignment(Element.ALIGN_CENTER);
            doc.add(mentions);
        }
    }

    /** 1234567 -> « 1 234 567,00 » (Ariary, 2 decimales). */
    static String ariary(BigDecimal montant) {
        DecimalFormatSymbols symboles = new DecimalFormatSymbols(Locale.FRANCE);
        symboles.setGroupingSeparator(' ');
        return new DecimalFormat("#,##0.00", symboles).format(montant.setScale(2, RoundingMode.HALF_UP));
    }

    private static PdfPCell valeur(String valeur, boolean grise, int alignement) {
        PdfPCell c = new PdfPCell(new Phrase(valeur, police(9, Font.NORMAL, null)));
        c.setBackgroundColor(grise ? FOND_CLAIR : Color.WHITE);
        c.setBorderColor(FOND_CLAIR);
        c.setPadding(5);
        c.setHorizontalAlignment(alignement);
        return c;
    }

    private static PdfPCell cellule() {
        PdfPCell c = new PdfPCell();
        c.setBorder(Rectangle.NO_BORDER);
        return c;
    }

    private static void ajouterSi(PdfPCell cellule, String texte) {
        if (texte != null && !texte.isBlank()) {
            cellule.addElement(new Paragraph(texte, police(9, Font.NORMAL, null)));
        }
    }

    private static Font police(float taille, int style, Color couleur) {
        Font f = new Font(Font.HELVETICA, taille, style);
        if (couleur != null) {
            f.setColor(couleur);
        }
        return f;
    }

    private static String joindre(String a, String b) {
        if (a == null) return b;
        if (b == null) return a;
        return a + "  ·  " + b;
    }

    private static String prefixe(String prefixe, String valeur) {
        return valeur == null ? null : prefixe + valeur;
    }
}
