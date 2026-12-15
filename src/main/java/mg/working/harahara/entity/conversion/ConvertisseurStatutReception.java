package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.StatutReception;

@Converter(autoApply = true)
public class ConvertisseurStatutReception extends ConvertisseurValeurSysteme<StatutReception> {

    public ConvertisseurStatutReception() {
        super(StatutReception.class);
    }
}
