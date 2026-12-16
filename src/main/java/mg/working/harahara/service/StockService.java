package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.Avoir;
import mg.working.harahara.entity.MouvementStock;
import mg.working.harahara.entity.OrdreFabrication;
import mg.working.harahara.entity.Reception;
import mg.working.harahara.entity.Stock;
import mg.working.harahara.entity.TypeMouvement;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.entity.Vente;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.MouvementStockRepository;
import mg.working.harahara.repository.StockRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Toute modification du stock passe par ce service : il met a jour la quantite et le CMUP
 * (en unites de stock) et ecrit le mouvement correspondant. Les methodes d'ecriture sont en
 * MANDATORY : elles s'executent dans la transaction du document (tout ou rien).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StockService {

    private final StockRepository stockRepository;
    private final MouvementStockRepository mouvementRepository;

    // ===================== Lecture =====================

    /** @param rupture seulement les articles actifs dont le stock est a 0 */
    public Page<Stock> rechercher(String texte, boolean rupture, Pageable pageable) {
        String q = texte == null ? "" : texte.trim();
        return rupture ? stockRepository.rechercherRuptures(q, pageable) : stockRepository.rechercher(q, pageable);
    }

    public BigDecimal valeurTotale() {
        return stockRepository.valeurTotale();
    }

    public Optional<Stock> trouverParArticle(Long articleId) {
        return stockRepository.findByArticleId(articleId);
    }

    public Page<MouvementStock> mouvements(Long articleId, int page) {
        return mouvementRepository.findByArticleId(articleId, PageRequest.of(Math.max(page, 0), 30,
                Sort.by(Sort.Direction.DESC, "dateMouvement").and(Sort.by(Sort.Direction.DESC, "id"))));
    }

    /** Quantite disponible par article, en unites de stock (0 si jamais en stock). */
    public Map<Long, BigDecimal> disponibles(Collection<Long> articleIds) {
        Map<Long, BigDecimal> resultat = new HashMap<>();
        articleIds.forEach(id -> resultat.put(id, BigDecimal.ZERO));
        stockRepository.findByArticleIdIn(articleIds)
                .forEach(s -> resultat.put(s.getArticle().getId(), s.getQuantite()));
        return resultat;
    }

    /** CMUP actuel par article (absent si jamais en stock), pour detecter les ventes a perte. */
    public Map<Long, BigDecimal> cmups(Collection<Long> articleIds) {
        Map<Long, BigDecimal> resultat = new HashMap<>();
        stockRepository.findByArticleIdIn(articleIds)
                .forEach(s -> resultat.put(s.getArticle().getId(), s.getCmup()));
        return resultat;
    }

    // ===================== Ecriture =====================

    /** Remise de matieres a un ouvrier : le mouvement retourne porte le CMUP a figer sur la ligne. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock sortirFabrication(Article article, BigDecimal quantite, OrdreFabrication ordre,
                                            Utilisateur utilisateur) {
        return sortir(article, quantite, TypeMouvement.SORTIE_FABRICATION, ordre.getNumero(), null, ordre, utilisateur);
    }

    /** Matiere non utilisee : elle rentre au CMUP auquel elle etait sortie, le CMUP est recalcule. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock retourMatiere(Article article, BigDecimal quantite, BigDecimal coutUnitaire,
                                        OrdreFabrication ordre, Utilisateur utilisateur) {
        return entrerDepuisOrdre(article, quantite, coutUnitaire, TypeMouvement.RETOUR_MATIERE, ordre, utilisateur);
    }

    /** Produits finis fabriques : ils entrent au cout de revient, qui alimente leur CMUP. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock entrerFabrication(Article article, BigDecimal quantite, BigDecimal coutRevient,
                                            OrdreFabrication ordre, Utilisateur utilisateur) {
        return entrerDepuisOrdre(article, quantite, coutRevient, TypeMouvement.ENTREE_FABRICATION, ordre, utilisateur);
    }

    private MouvementStock entrerDepuisOrdre(Article article, BigDecimal quantite, BigDecimal coutUnitaire,
                                             TypeMouvement type, OrdreFabrication ordre, Utilisateur utilisateur) {
        verifierQuantite(quantite);
        Stock stock = stockRepository.findPourMiseAJour(article.getId())
                .orElseGet(() -> stockRepository.save(new Stock(article)));
        stock.entrer(quantite, coutUnitaire);
        return tracer(stock, type, quantite, coutUnitaire, ordre.getNumero(), null, null, null, ordre, utilisateur);
    }

    /**
     * Entree des marchandises d'une reception validee. Quantite et cout HT en unites de STOCK
     * (paquets deja convertis) : le CMUP est recalcule.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock entrerAchat(Article article, BigDecimal quantite, BigDecimal coutUnitaire,
                                      Reception reception, Utilisateur utilisateur) {
        verifierQuantite(quantite);
        Stock stock = stockRepository.findPourMiseAJour(article.getId())
                .orElseGet(() -> stockRepository.save(new Stock(article)));
        stock.entrer(quantite, coutUnitaire);
        return tracer(stock, TypeMouvement.ENTREE_ACHAT, quantite, coutUnitaire, reception.getNumero(),
                null, null, reception, null, utilisateur);
    }

    /**
     * Retour client sur avoir : la marchandise rentre au cout auquel elle etait sortie
     * (CMUP fige sur la facture), le CMUP est recalcule. Quantite en unites de stock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock retourVente(Article article, BigDecimal quantite, BigDecimal coutUnitaire,
                                      Avoir avoir, Utilisateur utilisateur) {
        verifierQuantite(quantite);
        Stock stock = stockRepository.findPourMiseAJour(article.getId())
                .orElseGet(() -> stockRepository.save(new Stock(article)));
        stock.entrer(quantite, coutUnitaire);
        return tracer(stock, TypeMouvement.RETOUR_VENTE, quantite, coutUnitaire, avoir.getNumero(),
                avoir.getVente(), avoir, null, null, utilisateur);
    }

    /**
     * Sortie de stock au CMUP (sans le modifier). Verrouille le stock et refuse une quantite
     * superieure au disponible : le stock ne devient jamais negatif.
     */
    private MouvementStock sortir(Article article, BigDecimal quantite, TypeMouvement type, String reference,
                                  Vente vente, OrdreFabrication ordre, Utilisateur utilisateur) {
        verifierQuantite(quantite);
        Stock stock = stockRepository.findPourMiseAJour(article.getId())
                .orElseThrow(() -> new RegleMetierException("Article " + article.getReference()
                        + " : aucun stock (jamais entré en stock)."));
        if (stock.getQuantite().compareTo(quantite) < 0) {
            throw new RegleMetierException("Stock insuffisant pour " + article.getReference() + " : "
                    + texte(stock.getQuantite()) + " " + uniteStock(article) + " disponible(s), "
                    + texte(quantite) + " demandé(s).");
        }
        stock.sortir(quantite);
        return tracer(stock, type, quantite, stock.getCmup(), reference, vente, null, null, ordre, utilisateur);
    }

    /** Sortie pour une vente validee : retourne le mouvement, dont le cout fige la marge. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock sortirVente(Article article, BigDecimal quantite, Vente vente, Utilisateur utilisateur) {
        return sortir(article, quantite, TypeMouvement.SORTIE_VENTE, vente.getNumero(), vente, null, utilisateur);
    }

    private MouvementStock tracer(Stock stock, TypeMouvement type, BigDecimal quantite, BigDecimal cout,
                                  String reference, Vente vente, Avoir avoir, Reception reception,
                                  OrdreFabrication ordre, Utilisateur utilisateur) {
        MouvementStock mouvement = new MouvementStock();
        mouvement.setArticle(stock.getArticle());
        mouvement.setType(type);
        mouvement.setQuantite(quantite);
        mouvement.setCoutUnitaire(cout);
        mouvement.setQuantiteApres(stock.getQuantite());
        mouvement.setCmupApres(stock.getCmup());
        mouvement.setReference(reference);
        mouvement.setVente(vente);
        mouvement.setAvoir(avoir);
        mouvement.setReception(reception);
        mouvement.setOrdreFabrication(ordre);
        mouvement.setUtilisateur(utilisateur);
        return mouvementRepository.save(mouvement);
    }

    private static void verifierQuantite(BigDecimal quantite) {
        if (quantite == null || quantite.signum() <= 0) {
            throw new IllegalArgumentException("Quantité de mouvement invalide : " + quantite);
        }
    }

    private static String texte(BigDecimal valeur) {
        return valeur.stripTrailingZeros().toPlainString();
    }

    private static String uniteStock(Article article) {
        return article.getUnite().getLibelle().toLowerCase();
    }
}
