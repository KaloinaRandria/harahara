package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.StatutFabrication;

@Converter(autoApply = true)
public class ConvertisseurStatutFabrication extends ConvertisseurValeurSysteme<StatutFabrication> {

    public ConvertisseurStatutFabrication() {
        super(StatutFabrication.class);
    }
}
