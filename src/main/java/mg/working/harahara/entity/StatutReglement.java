package mg.working.harahara.entity;

/** Etat de reglement d'une commande d'achat (calcule, non stocke ; libelles en base). */
public enum StatutReglement implements ValeurSysteme {
    /** Rien de recu ni de paye. */
    RIEN_A_PAYER(1),
    NON_REGLEE(2),
    PARTIELLE(3),
    REGLEE(4),
    /** Une partie du du a depasse son echeance. */
    EN_RETARD(5),
    /** Paye plus que le du (acompte avant reception, ou trop-verse). */
    AVANCE(6);

    private final short id;

    StatutReglement(int id) {
        this.id = (short) id;
    }

    @Override
    public short getId() {
        return id;
    }

    @Override
    public String getTable() {
        return "statut_reglement";
    }

    /** Libelle affiche (table statut_reglement). */
    public String getLibelle() {
        return LibellesSysteme.libelle(this);
    }

    /** Couleur Bootstrap du badge (text-bg-...). */
    public String getCouleur() {
        return LibellesSysteme.couleur(this);
    }
}
