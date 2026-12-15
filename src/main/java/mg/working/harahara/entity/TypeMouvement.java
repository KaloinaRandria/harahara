package mg.working.harahara.entity;

/**
 * Nature d'un mouvement de stock ; le sens (+1 entree, -1 sortie) est fige dans le code.
 * Stocke en base par son id (mouvement_stock.type_mouvement_id). La fabrication
 * et les inventaires ajouteront leurs types avec leurs modules.
 */
public enum TypeMouvement implements ValeurSysteme {
    STOCK_INITIAL(1, 1),
    SORTIE_VENTE(2, -1),
    RETOUR_VENTE(3, 1),
    /** Reception d'une commande d'achat validee. */
    ENTREE_ACHAT(4, 1);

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
