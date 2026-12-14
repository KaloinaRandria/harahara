package mg.working.harahara.entity;

/** Type de client. Stocke en base par son id (client.type_client_id). */
public enum TypeClient implements ValeurSysteme {
    PARTICULIER(1),
    /** Entreprise : NIF et STAT obligatoires (mentions des factures). */
    PROFESSIONNEL(2);

    private final short id;

    TypeClient(int id) {
        this.id = (short) id;
    }

    @Override
    public short getId() {
        return id;
    }

    @Override
    public String getTable() {
        return "type_client";
    }

    public String getLibelle() {
        return LibellesSysteme.libelle(this);
    }

    public String getCouleur() {
        return LibellesSysteme.couleur(this);
    }
}
