package mg.working.harahara.dto;

import java.math.BigDecimal;

/**
 * Article propose a l'ouverture d'un inventaire ; quantite et valeur dans l'entrepot choisi.
 *
 * @param classe        classe ABC sur la valeur du stock au CMUP (A = 80 % de la valeur)
 * @param dejaStocke    deja passe par cet entrepot (quantite 0 comprise) : compte par un inventaire complet
 * @param inventaireGel numero de l'inventaire ouvert qui gele deja l'article (null sinon)
 */
public record ArticleAInventorier(Long id, String reference, String designation, String unite,
                                  BigDecimal quantite, BigDecimal valeur, String classe,
                                  boolean actif, boolean dejaStocke, String inventaireGel) {

    public boolean isGele() {
        return inventaireGel != null;
    }
}
