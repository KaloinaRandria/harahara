package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.TypeInventaire;

@Converter(autoApply = true)
public class ConvertisseurTypeInventaire extends ConvertisseurValeurSysteme<TypeInventaire> {

    public ConvertisseurTypeInventaire() {
        super(TypeInventaire.class);
    }
}
