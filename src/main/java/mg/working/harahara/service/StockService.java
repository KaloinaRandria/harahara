package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.Avoir;
import mg.working.harahara.entity.Entrepot;
import mg.working.harahara.entity.Inventaire;
import mg.working.harahara.entity.LigneInventaire;
import mg.working.harahara.entity.MouvementStock;
import mg.working.harahara.entity.OrdreFabrication;
import mg.working.harahara.entity.Reception;
import mg.working.harahara.entity.Stock;
import mg.working.harahara.entity.StockEntrepot;
import mg.working.harahara.entity.Transfert;
import mg.working.harahara.entity.TypeMouvement;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.entity.Vente;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.InventaireRepository;
import mg.working.harahara.repository.MouvementStockRepository;
import mg.working.harahara.repository.StockEntrepotRepository;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Toute modification du stock passe par ce service : il met a jour la quantite et le CMUP
 * (en unites de stock), la repartition par entrepot, et ecrit le mouvement correspondant. Les methodes d'ecriture sont en
 * MANDATORY : elles s'executent dans la transaction du document (tout ou rien).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StockService {

    private final StockRepository stockRepository;
    private final StockEntrepotRepository stockEntrepotRepository;
    private final MouvementStockRepository mouvementRepository;
    private final InventaireRepository inventaireRepository;

    // ===================== Lecture =====================

    /**
     * @param entrepotId null = tous ; sinon, les articles en stock dans cet entrepot
     * @param rupture    seulement les articles actifs dont le stock (celui de l'entrepot si precise) est a 0
     */
    public Page<Stock> rechercher(String texte, Long entrepotId, boolean rupture, Pageable pageable) {
        String q = texte == null ? "" : texte.trim();
        if (entrepotId != null) {
            return rupture ? stockRepository.rechercherRupturesEntrepot(q, entrepotId, pageable)
                    : stockRepository.rechercherEntrepot(q, entrepotId, pageable);
        }
        return rupture ? stockRepository.rechercherRuptures(q, pageable) : stockRepository.rechercher(q, pageable);
    }

    /** @param entrepotId null = tous les entrepots */
    public BigDecimal valeurTotale(Long entrepotId) {
        return entrepotId == null ? stockRepository.valeurTotale() : stockEntrepotRepository.valeurEntrepot(entrepotId);
    }

    public Optional<Stock> trouverParArticle(Long articleId) {
        return stockRepository.findByArticleId(articleId);
    }

    /** @param entrepotId null = tous les entrepots */
    public Page<MouvementStock> mouvements(Long articleId, Long entrepotId, int page) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), 30,
                Sort.by(Sort.Direction.DESC, "dateMouvement").and(Sort.by(Sort.Direction.DESC, "id")));
        return entrepotId == null ? mouvementRepository.findByArticleId(articleId, pageable)
                : mouvementRepository.findByArticleIdAndEntrepotId(articleId, entrepotId, pageable);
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

    // ===================== Repartition par entrepot =====================

    /** Repartition des articles demandes : id article -> entrepots ou il est deja passe (quantite 0 comprise). */
    public Map<Long, List<StockEntrepot>> repartition(Collection<Long> articleIds) {
        if (articleIds.isEmpty()) {
            return Map.of();
        }
        return stockEntrepotRepository.repartition(articleIds).stream()
                .collect(Collectors.groupingBy(se -> se.getArticle().getId()));
    }

    /** id entrepot -> id article -> quantite disponible ; seules les quantites > 0 figurent. */
    public Map<Long, Map<Long, BigDecimal>> disponiblesParEntrepot(Collection<Long> articleIds) {
        Map<Long, Map<Long, BigDecimal>> resultat = new HashMap<>();
        if (!articleIds.isEmpty()) {
            for (Object[] l : stockEntrepotRepository.quantites(articleIds)) {
                resultat.computeIfAbsent((Long) l[0], id -> new HashMap<>()).put((Long) l[1], (BigDecimal) l[2]);
            }
        }
        return resultat;
    }

    /** Leve une exception si l'entrepot n'a pas la quantite demandee (sans verrou : controle avant saisie). */
    public void verifierDisponible(Article article, Entrepot entrepot, BigDecimal demande) {
        BigDecimal disponible = disponiblesParEntrepot(List.of(article.getId()))
                .getOrDefault(entrepot.getId(), Map.of()).getOrDefault(article.getId(), BigDecimal.ZERO);
        if (disponible.compareTo(demande) < 0) {
            throw stockInsuffisant(article, entrepot, disponible, demande);
        }
    }

    /** Message qui indique aussi dans quels autres entrepots l'article se trouve. */
    private RegleMetierException stockInsuffisant(Article article, Entrepot entrepot, BigDecimal disponible,
                                                  BigDecimal demande) {
        String ailleurs = repartition(List.of(article.getId())).getOrDefault(article.getId(), List.of()).stream()
                .filter(se -> !se.getEntrepot().getId().equals(entrepot.getId()) && se.getQuantite().signum() > 0)
                .map(se -> texte(se.getQuantite()) + " dans « " + se.getEntrepot().getNom() + " »")
                .collect(Collectors.joining(", "));
        return new RegleMetierException("Stock insuffisant pour " + article.getReference() + " dans « "
                + entrepot.getNom() + " » : " + texte(disponible) + " " + uniteStock(article) + " disponible(s), "
                + texte(demande) + " demandé(s)." + (ailleurs.isEmpty() ? "" : " Ailleurs : " + ailleurs + "."));
    }

    // ===================== Documents =====================

    /** Remise de matieres a un ouvrier : le mouvement retourne porte le CMUP a figer sur la ligne. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock sortirFabrication(Article article, BigDecimal quantite, OrdreFabrication ordre,
                                            Utilisateur utilisateur) {
        return sortir(article, ordre.getEntrepot(), quantite, TypeMouvement.SORTIE_FABRICATION, ordre.getNumero(),
                utilisateur, m -> m.setOrdreFabrication(ordre));
    }

    /** Matiere non utilisee : elle revient dans son entrepot au CMUP auquel elle etait sortie, le CMUP est recalcule. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock retourMatiere(Article article, BigDecimal quantite, BigDecimal coutUnitaire,
                                        OrdreFabrication ordre, Utilisateur utilisateur) {
        return entrer(article, ordre.getEntrepot(), quantite, coutUnitaire, TypeMouvement.RETOUR_MATIERE,
                ordre.getNumero(), utilisateur, m -> m.setOrdreFabrication(ordre));
    }

    /** Produits finis fabriques : ils entrent au cout de revient, qui alimente leur CMUP. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock entrerFabrication(Article article, BigDecimal quantite, BigDecimal coutRevient,
                                            OrdreFabrication ordre, Utilisateur utilisateur) {
        return entrer(article, ordre.getEntrepotProduit(), quantite, coutRevient, TypeMouvement.ENTREE_FABRICATION,
                ordre.getNumero(), utilisateur, m -> m.setOrdreFabrication(ordre));
    }

    /**
     * Entree des marchandises d'une reception validee. Quantite et cout HT en unites de STOCK
     * (paquets deja convertis) : le CMUP est recalcule.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock entrerAchat(Article article, BigDecimal quantite, BigDecimal coutUnitaire,
                                      Reception reception, Utilisateur utilisateur) {
        return entrer(article, reception.getEntrepot(), quantite, coutUnitaire, TypeMouvement.ENTREE_ACHAT,
                reception.getNumero(), utilisateur, m -> m.setReception(reception));
    }

    /**
     * Retour client sur avoir : la marchandise rentre au cout auquel elle etait sortie
     * (CMUP fige sur la facture), le CMUP est recalcule. Quantite en unites de stock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock retourVente(Article article, BigDecimal quantite, BigDecimal coutUnitaire,
                                      Avoir avoir, Utilisateur utilisateur) {
        return entrer(article, avoir.getEntrepot(), quantite, coutUnitaire, TypeMouvement.RETOUR_VENTE,
                avoir.getNumero(), utilisateur, m -> {
                    m.setVente(avoir.getVente());
                    m.setAvoir(avoir);
                });
    }

    /** Sortie pour une vente validee : retourne le mouvement, dont le cout fige la marge. */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock sortirVente(Article article, BigDecimal quantite, Vente vente, Utilisateur utilisateur) {
        return sortir(article, vente.getEntrepot(), quantite, TypeMouvement.SORTIE_VENTE, vente.getNumero(),
                utilisateur, m -> m.setVente(vente));
    }

    /** Deplace un article d'un entrepot a l'autre : la quantite totale et le CMUP ne changent pas. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void transferer(Article article, BigDecimal quantite, Transfert transfert) {
        verifierQuantite(quantite);
        Stock stock = verrouiller(article);
        StockEntrepot depart = ouvrir(article, transfert.getSource(), null);
        StockEntrepot arrivee = ouvrir(article, transfert.getDestination(), null);
        if (depart.getQuantite().compareTo(quantite) < 0) {
            throw stockInsuffisant(article, transfert.getSource(), depart.getQuantite(), quantite);
        }
        depart.varier(quantite.negate());
        tracer(stock, depart, TypeMouvement.TRANSFERT_SORTIE, quantite, stock.getCmup(), transfert.getNumero(),
                transfert.getSaisiPar(), m -> m.setTransfert(transfert));
        arrivee.varier(quantite);
        tracer(stock, arrivee, TypeMouvement.TRANSFERT_ENTREE, quantite, stock.getCmup(), transfert.getNumero(),
                transfert.getSaisiPar(), m -> m.setTransfert(transfert));
    }

    // ===================== Inventaires =====================

    /** Articles geles dans l'entrepot par un inventaire ouvert : id article -> numero d'inventaire. */
    public Map<Long, String> articlesGeles(Long entrepotId) {
        Map<Long, String> resultat = new HashMap<>();
        for (Object[] l : inventaireRepository.articlesGeles(entrepotId, InventaireRepository.OUVERTS)) {
            resultat.put((Long) l[0], (String) l[1]);
        }
        return resultat;
    }

    /**
     * Met le stock de l'entrepot au niveau compte. L'ecart entre ou sort au CMUP actuel, sans le
     * modifier (un ecart d'inventaire n'est pas un achat).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public MouvementStock ajusterInventaire(LigneInventaire ligne, Utilisateur utilisateur) {
        Inventaire inventaire = ligne.getInventaire();
        Article article = ligne.getArticle();
        Stock stock = verrouiller(article);
        StockEntrepot part = ouvrir(article, inventaire.getEntrepot(), inventaire.getId());
        if (part.getQuantite().compareTo(ligne.getQuantiteTheorique()) != 0) {
            throw new RegleMetierException("Article " + article.getReference() + " : le stock actuel ("
                    + texte(part.getQuantite()) + ") ne correspond plus au stock figé à l'ouverture ("
                    + texte(ligne.getQuantiteTheorique()) + "). Annulez et recommencez l'inventaire.");
        }
        BigDecimal ecart = ligne.getEcart();
        BigDecimal quantite = ecart.abs();
        boolean surplus = ecart.signum() > 0;
        if (surplus) {
            stock.entrer(quantite, stock.getCmup());
        } else {
            stock.sortir(quantite);
        }
        part.varier(ecart);
        return tracer(stock, part, surplus ? TypeMouvement.AJUSTEMENT_POSITIF : TypeMouvement.AJUSTEMENT_NEGATIF,
                quantite, stock.getCmup(), inventaire.getNumero(), utilisateur, m -> m.setInventaire(inventaire));
    }

    // ===================== Entree, sortie, trace =====================

    private MouvementStock entrer(Article article, Entrepot entrepot, BigDecimal quantite, BigDecimal coutUnitaire,
                                  TypeMouvement type, String reference, Utilisateur utilisateur,
                                  Consumer<MouvementStock> document) {
        verifierQuantite(quantite);
        Stock stock = verrouiller(article);
        StockEntrepot part = ouvrir(article, entrepot, null);
        stock.entrer(quantite, coutUnitaire);
        part.varier(quantite);
        return tracer(stock, part, type, quantite, coutUnitaire, reference, utilisateur, document);
    }

    /**
     * Sortie au CMUP (sans le modifier). Refuse une quantite superieure au disponible de
     * l'ENTREPOT, meme s'il en reste ailleurs : le stock ne devient jamais negatif.
     */
    private MouvementStock sortir(Article article, Entrepot entrepot, BigDecimal quantite, TypeMouvement type,
                                  String reference, Utilisateur utilisateur, Consumer<MouvementStock> document) {
        verifierQuantite(quantite);
        Stock stock = verrouiller(article);
        StockEntrepot part = ouvrir(article, entrepot, null);
        if (part.getQuantite().compareTo(quantite) < 0) {
            throw stockInsuffisant(article, entrepot, part.getQuantite(), quantite);
        }
        stock.sortir(quantite);
        part.varier(quantite.negate());
        return tracer(stock, part, type, quantite, stock.getCmup(), reference, utilisateur, document);
    }

    /** Un seul verrou par article, sur son stock total : il protege aussi la repartition par entrepot. */
    private Stock verrouiller(Article article) {
        return stockRepository.findPourMiseAJour(article.getId())
                .orElseGet(() -> stockRepository.save(new Stock(article)));
    }

    /**
     * Part de l'article dans l'entrepot, a lire APRES {@link #verrouiller}. Refuse un entrepot
     * desactive et un article gele par un inventaire ouvert dans cet entrepot.
     *
     * @param inventaireAutorise inventaire en cours de validation, seul a pouvoir bouger ses articles
     */
    private StockEntrepot ouvrir(Article article, Entrepot entrepot, Long inventaireAutorise) {
        if (!entrepot.isActif()) {
            throw new RegleMetierException("L'entrepôt « " + entrepot.getNom()
                    + " » est désactivé : aucun mouvement de stock possible.");
        }
        List<String> bloquants = inventaireRepository.findContenantArticle(article.getId(), entrepot.getId(),
                        InventaireRepository.OUVERTS).stream()
                .filter(i -> !i.getId().equals(inventaireAutorise)).map(Inventaire::getNumero).toList();
        if (!bloquants.isEmpty()) {
            throw new RegleMetierException("Article " + article.getReference() + " en cours d'inventaire dans « "
                    + entrepot.getNom() + " » (" + String.join(", ", bloquants) + ") : aucun mouvement possible avant "
                    + "la validation ou l'annulation de l'inventaire.");
        }
        return stockEntrepotRepository.findByArticleIdAndEntrepotId(article.getId(), entrepot.getId())
                .orElseGet(() -> stockEntrepotRepository.save(new StockEntrepot(article, entrepot)));
    }

    /** @param document rattache le mouvement a son document d'origine */
    private MouvementStock tracer(Stock stock, StockEntrepot part, TypeMouvement type, BigDecimal quantite,
                                  BigDecimal cout, String reference, Utilisateur utilisateur,
                                  Consumer<MouvementStock> document) {
        MouvementStock mouvement = new MouvementStock();
        mouvement.setArticle(stock.getArticle());
        mouvement.setEntrepot(part.getEntrepot());
        mouvement.setType(type);
        mouvement.setQuantite(quantite);
        mouvement.setCoutUnitaire(cout);
        mouvement.setQuantiteApres(stock.getQuantite());
        mouvement.setQuantiteApresEntrepot(part.getQuantite());
        mouvement.setCmupApres(stock.getCmup());
        mouvement.setReference(reference);
        mouvement.setUtilisateur(utilisateur);
        document.accept(mouvement);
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
