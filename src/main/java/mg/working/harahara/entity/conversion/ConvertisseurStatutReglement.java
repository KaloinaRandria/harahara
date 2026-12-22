package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.StatutReglement;

@Converter(autoApply = true)
public class ConvertisseurStatutReglement extends ConvertisseurValeurSysteme<StatutReglement> {

    public ConvertisseurStatutReglement() {
        super(StatutReglement.class);
    }
}
