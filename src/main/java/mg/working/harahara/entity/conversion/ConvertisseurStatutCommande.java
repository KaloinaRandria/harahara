package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.StatutCommande;

@Converter(autoApply = true)
public class ConvertisseurStatutCommande extends ConvertisseurValeurSysteme<StatutCommande> {

    public ConvertisseurStatutCommande() {
        super(StatutCommande.class);
    }
}
