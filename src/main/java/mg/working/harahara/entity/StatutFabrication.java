package mg.working.harahara.entity;


/**
 * Cycle de vie d'un ordre de fabrication : BROUILLON -> REMISE_A_VALIDER -> EN_COURS
 * -> CLOTURE_A_VALIDER -> TERMINE. Un refus revient a l'etape precedente ; ANNULE est possible
 * tant que les matieres ne sont pas sorties. Stocke en base par son id (ordre_fabrication.statut_id).
 */
public enum StatutFabrication implements ValeurSysteme {
    BROUILLON(1),
    /** Un CHECKER (autre personne) doit controler avant la sortie des matieres. */
    REMISE_A_VALIDER(2),
    /** Matieres sorties du stock, chez l'ouvrier. */
    EN_COURS(3),
    /** Retour de l'ouvrier saisi : un CHECKER doit controler avant l'entree en stock. */
    CLOTURE_A_VALIDER(4),
    TERMINE(5),
    ANNULE(6);

    private final short id;

    StatutFabrication(int id) {
        this.id = (short) id;
    }

    @Override
    public short getId() {
        return id;
    }

    @Override
    public String getTable() {
        return "statut_fabrication";
    }

    public String getLibelle() {
        return LibellesSysteme.libelle(this);
    }

    public String getCouleur() {
        return LibellesSysteme.couleur(this);
    }

    /** Les matieres ne sont pas encore sorties : modifiable et annulable par l'auteur. */
    public boolean isAvantRemise() {
        return this == BROUILLON || this == REMISE_A_VALIDER;
    }

    /** Un controleur doit intervenir. */
    public boolean isAValider() {
        return this == REMISE_A_VALIDER || this == CLOTURE_A_VALIDER;
    }
}
