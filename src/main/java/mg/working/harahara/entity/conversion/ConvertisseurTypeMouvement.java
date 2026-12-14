package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.TypeMouvement;

@Converter(autoApply = true)
public class ConvertisseurTypeMouvement extends ConvertisseurValeurSysteme<TypeMouvement> {

    public ConvertisseurTypeMouvement() {
        super(TypeMouvement.class);
    }
}
