package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.StatutInventaire;

@Converter(autoApply = true)
public class ConvertisseurStatutInventaire extends ConvertisseurValeurSysteme<StatutInventaire> {

    public ConvertisseurStatutInventaire() {
        super(StatutInventaire.class);
    }
}
