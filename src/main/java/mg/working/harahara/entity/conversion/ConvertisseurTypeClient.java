package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.TypeClient;

@Converter(autoApply = true)
public class ConvertisseurTypeClient extends ConvertisseurValeurSysteme<TypeClient> {

    public ConvertisseurTypeClient() {
        super(TypeClient.class);
    }
}
