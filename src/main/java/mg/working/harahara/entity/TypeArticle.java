package mg.working.harahara.entity;

/**
 * Nature d'un article. Stocke en base par son id (article.type_article_id).
 * <ul>
 *   <li>MATIERE_PREMIERE : achetee puis consommee par la fabrication (ex. lame ressort au kg) ;</li>
 *   <li>PRODUIT_FINI : fabrique puis vendu, jamais achete (ex. beche) ;</li>
 *   <li>NEGOCE : achete puis revendu tel quel.</li>
 * </ul>
 */
public enum TypeArticle implements ValeurSysteme {
    MATIERE_PREMIERE(1),
    PRODUIT_FINI(2),
    NEGOCE(3);

    private final short id;

    TypeArticle(int id) {
        this.id = (short) id;
    }

    @Override
    public short getId() {
        return id;
    }

    @Override
    public String getTable() {
        return "type_article";
    }

    public String getLibelle() {
        return LibellesSysteme.libelle(this);
    }

    public String getCouleur() {
        return LibellesSysteme.couleur(this);
    }

    public String getDescription() {
        return LibellesSysteme.description(this);
    }

    /** Peut figurer sur une commande d'achat (un produit fini vient uniquement de la fabrication). */
    public boolean isAchetable() {
        return this != PRODUIT_FINI;
    }

    /** Peut figurer sur une facture : produit fini et negoce ; une matiere premiere part en fabrication. */
    public boolean isVendable() {
        return this != MATIERE_PREMIERE;
    }

    /** Peut entrer dans une nomenclature : matiere premiere ou negoce (ex. clous), jamais un produit fini. */
    public boolean isConsommable() {
        return this != PRODUIT_FINI;
    }
}
