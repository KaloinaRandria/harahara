package mg.working.harahara.entity;

/**
 * Nature d'un mouvement de stock ; le sens (+1 entree, -1 sortie) est fige dans le code.
 * Stocke en base par son id (mouvement_stock.type_mouvement_id).
 */
public enum TypeMouvement implements ValeurSysteme {
    STOCK_INITIAL(1, 1),
    SORTIE_VENTE(2, -1),
    RETOUR_VENTE(3, 1),
    /** Reception d'une commande d'achat validee. */
    ENTREE_ACHAT(4, 1),
    /** Matieres remises a l'ouvrier (remise validee). */
    SORTIE_FABRICATION(5, -1),
    /** Matieres non utilisees rendues par l'ouvrier (cloture validee). */
    RETOUR_MATIERE(6, 1),
    /** Produits finis fabriques, au cout de revient (cloture validee). */
    ENTREE_FABRICATION(7, 1),
    /** Depart de l'entrepot source ; toujours suivi d'un TRANSFERT_ENTREE de meme quantite. */
    TRANSFERT_SORTIE(8, -1),
    TRANSFERT_ENTREE(9, 1),
    /** Surplus constate par un inventaire valide, au CMUP. */
    AJUSTEMENT_POSITIF(10, 1),
    /** Manquant constate par un inventaire valide, au CMUP. */
    AJUSTEMENT_NEGATIF(11, -1);

    private final short id;
    private final int sens;

    TypeMouvement(int id, int sens) {
        this.id = (short) id;
        this.sens = sens;
    }

    @Override
    public short getId() {
        return id;
    }

    @Override
    public String getTable() {
        return "type_mouvement";
    }

    public String getLibelle() {
        return LibellesSysteme.libelle(this);
    }

    public String getCouleur() {
        return LibellesSysteme.couleur(this);
    }

    /** +1 entree, -1 sortie. */
    public int getSens() {
        return sens;
    }

    public boolean isEntree() {
        return sens > 0;
    }
}
