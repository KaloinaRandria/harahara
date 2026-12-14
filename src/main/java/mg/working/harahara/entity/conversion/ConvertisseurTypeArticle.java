package mg.working.harahara.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.harahara.entity.TypeArticle;

@Converter(autoApply = true)
public class ConvertisseurTypeArticle extends ConvertisseurValeurSysteme<TypeArticle> {

    public ConvertisseurTypeArticle() {
        super(TypeArticle.class);
    }
}
