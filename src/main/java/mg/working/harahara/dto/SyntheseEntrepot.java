package mg.working.harahara.dto;

import java.math.BigDecimal;

/**
 * Contenu d'un entrepot.
 *
 * @param articles nombre d'articles en stock (quantite > 0)
 * @param valeur   valeur au CMUP, en Ariary
 */
public record SyntheseEntrepot(long articles, BigDecimal valeur) {

    public static final SyntheseEntrepot VIDE = new SyntheseEntrepot(0, BigDecimal.ZERO);
}
