package mg.working.harahara.entity;

/**
 * Cycle de vie d'une reception : A_VALIDER -> VALIDEE, ou A_VALIDER -> REJETEE -> (corrigee) A_VALIDER.
 * Stocke en base par son id (reception.statut_id).
 */
public enum StatutReception implements ValeurSysteme {
    /** Saisie par un MAKER : un CHECKER (autre personne) doit controler. */
    A_VALIDER(1),
    /** Marchandises entrees en stock : plus modifiable ni supprimable. */
    VALIDEE(2),
    /** Renvoyee a son auteur, avec un motif. */
    REJETEE(3);

    private final short id;

    StatutReception(int id) {
        this.id = (short) id;
    }

    @Override
    public short getId() {
        return id;
    }

    @Override
    public String getTable() {
        return "statut_reception";
    }

    public String getLibelle() {
        return LibellesSysteme.libelle(this);
    }

    public String getCouleur() {
        return LibellesSysteme.couleur(this);
    }
}
