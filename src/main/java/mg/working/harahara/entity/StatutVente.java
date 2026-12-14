package mg.working.harahara.entity;

/**
 * Cycle de vie d'une vente : BROUILLON -> VALIDEE, ou BROUILLON -> A_VALIDER -> VALIDEE / BROUILLON (refus).
 * Stocke en base par son id (vente.statut_id).
 */
public enum StatutVente implements ValeurSysteme {
    BROUILLON(1),
    /** Remise au-dela du plafond ou prix sous le CMUP : un CHECKER doit approuver. */
    A_VALIDER(2),
    /** Facture emise : stock sorti, numero attribue, plus modifiable. */
    VALIDEE(3);

    private final short id;

    StatutVente(int id) {
        this.id = (short) id;
    }

    @Override
    public short getId() {
        return id;
    }

    @Override
    public String getTable() {
        return "statut_vente";
    }

    public String getLibelle() {
        return LibellesSysteme.libelle(this);
    }

    public String getCouleur() {
        return LibellesSysteme.couleur(this);
    }
}
