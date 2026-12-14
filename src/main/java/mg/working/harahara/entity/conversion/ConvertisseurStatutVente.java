package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.StatutVente;

@Converter(autoApply = true)
public class ConvertisseurStatutVente extends ConvertisseurValeurSysteme<StatutVente> {

    public ConvertisseurStatutVente() {
        super(StatutVente.class);
    }
}
