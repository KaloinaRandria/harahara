package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.HistoriquePrixVente;
import mg.working.harahara.entity.TypeArticle;
import mg.working.harahara.entity.Unite;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.ArticleRepository;
import mg.working.harahara.repository.HistoriquePrixVenteRepository;
import mg.working.harahara.repository.NomenclatureRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ArticleService {

    private final ArticleRepository articleRepository;
    private final NumerotationService numerotationService;
    private final ReferentielService referentielService;
    private final HistoriquePrixVenteRepository historiquePrixRepository;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final StockService stockService;
    private final NomenclatureRepository nomenclatureRepository;

    /**
     * @param type  null = tous les types
     * @param actif null = tous, true = actifs, false = inactifs
     */
    public Page<Article> rechercher(String texte, TypeArticle type, Boolean actif, Pageable pageable) {
        return articleRepository.rechercher(texte == null ? "" : texte.trim(), type, actif, pageable);
    }

    public Article trouver(Long id) {
        return articleRepository.findById(id)
                .orElseThrow(() -> new ElementIntrouvableException("Article", id));
    }

    /** Articles actifs qui peuvent etre commandes (matieres premieres et negoce). */
    public List<Article> listerAchetables() {
        return articleRepository.findByActifTrueAndTypeInOrderByDesignationAsc(
                Arrays.stream(TypeArticle.values()).filter(TypeArticle::isAchetable).toList());
    }

    /** Articles actifs qui peuvent entrer dans une nomenclature (matieres premieres et negoce). */
    public List<Article> listerConsommables() {
        return articleRepository.findByActifTrueAndTypeInOrderByDesignationAsc(
                Arrays.stream(TypeArticle.values()).filter(TypeArticle::isConsommable).toList());
    }

    /** Produits finis actifs, fabriques a partir d'une nomenclature. */
    public List<Article> listerProduitsFinis() {
        return articleRepository.findByActifTrueAndTypeInOrderByDesignationAsc(List.of(TypeArticle.PRODUIT_FINI));
    }

    /** Historique des prix de vente, le plus recent en premier. */
    public List<HistoriquePrixVente> historiquePrix(Long articleId) {
        return historiquePrixRepository.findByArticleIdOrderByDateChangementDescIdDesc(articleId);
    }

    /**
     * Cree l'article (id null) ou met a jour ses champs modifiables.
     * La reference est generee a la creation et ne change plus ensuite.
     *
     * @param peutFixerPrix l'utilisateur peut changer les prix de vente (ADMIN) ; sinon les prix
     *                      saisis sont ignores et ceux de l'article conserves
     */
    @Transactional
    public Article enregistrer(Article saisie, String username, boolean peutFixerPrix) {
        Article article;
        if (saisie.getId() == null) {
            article = new Article();
            article.setReference(nouvelleReference());
        } else {
            article = trouver(saisie.getId());
            verifierFabrication(saisie, article);
        }
        article.setDesignation(saisie.getDesignation().trim());
        article.setType(saisie.getType());
        Short uniteId = saisie.getUnite() == null ? null : saisie.getUnite().getId();
        article.setUnite(referentielService.choisirUnite(uniteId, article.getUnite()));
        appliquerConditionnement(saisie, article);
        article.setDescription(vide(saisie.getDescription()));

        BigDecimal ancienPrix = article.getPrixVenteHt();
        BigDecimal ancienPrixPaquet = article.getPrixVenteConditionnementHt();
        if (peutFixerPrix) {
            appliquerPrix(saisie, article);
        } else {
            // type devenu non vendable, ou conditionnement retire : ces prix n'ont plus de sens
            if (!article.getType().isVendable()) {
                article.setPrixVenteHt(null);
                article.setPrixVenteConditionnementHt(null);
            }
            if (!article.isAchatParConditionnement()) {
                article.setPrixVenteConditionnementHt(null);
            }
        }
        Article enregistre = articleRepository.save(article);
        tracerPrix(enregistre, ancienPrix, ancienPrixPaquet, saisie.getMotifPrix(), username);
        return enregistre;
    }

    /** Type et unite figes des que l'article figure dans une recette ou un ordre : leurs quantites en dependent. */
    private void verifierFabrication(Article saisie, Article article) {
        boolean typeChange = saisie.getType() != article.getType();
        boolean uniteChange = saisie.getUnite() != null && saisie.getUnite().getId() != null
                && !saisie.getUnite().getId().equals(article.getUnite().getId());
        if ((typeChange || uniteChange) && nomenclatureRepository.utiliseArticle(article.getId())) {
            throw new RegleMetierException(typeChange ? "type" : "unite.id",
                    "Non modifiable : l'article figure dans une nomenclature ou un ordre de fabrication");
        }
    }

    /**
     * Prix de vente : seulement pour un article vendable (produit fini, negoce) ; le prix
     * du conditionnement exige un conditionnement et un prix a l'unite.
     */
    private void appliquerPrix(Article saisie, Article article) {
        BigDecimal prix = saisie.getPrixVenteHt();
        BigDecimal prixPaquet = article.isAchatParConditionnement() ? saisie.getPrixVenteConditionnementHt() : null;
        if ((prix != null || prixPaquet != null) && !article.getType().isVendable()) {
            throw new RegleMetierException("prixVenteHt", "Une " + article.getType().getLibelle().toLowerCase()
                    + " ne se vend pas : laissez les prix de vente vides");
        }
        if (prixPaquet != null && prix == null) {
            throw new RegleMetierException("prixVenteHt", "Indiquez aussi le prix à l'unité");
        }
        article.setPrixVenteHt(prix);
        article.setPrixVenteConditionnementHt(prixPaquet);
    }

    /** Une ligne d'historique par prix modifie (unite de stock, conditionnement), avec le CMUP du moment. */
    private void tracerPrix(Article article, BigDecimal ancienPrix, BigDecimal ancienPrixPaquet,
                            String motif, String username) {
        boolean prixChange = !memeMontant(ancienPrix, article.getPrixVenteHt());
        boolean paquetChange = !memeMontant(ancienPrixPaquet, article.getPrixVenteConditionnementHt());
        if (!prixChange && !paquetChange) {
            return;
        }
        var utilisateur = utilisateurConnecte.trouver(username);
        BigDecimal cmup = stockService.trouverParArticle(article.getId()).map(s -> s.getCmup()).orElse(null);
        if (prixChange) {
            historiquePrixRepository.save(historique(article, article.getUnite(), ancienPrix,
                    article.getPrixVenteHt(), cmup, motif, utilisateur));
        }
        if (paquetChange) {
            Unite unitePaquet = article.getUniteAchat() != null ? article.getUniteAchat() : article.getUnite();
            historiquePrixRepository.save(historique(article, unitePaquet, ancienPrixPaquet,
                    article.getPrixVenteConditionnementHt(), cmup, motif, utilisateur));
        }
    }

    private static HistoriquePrixVente historique(Article article, Unite unite, BigDecimal ancien, BigDecimal nouveau,
                                                  BigDecimal cmup, String motif,
                                                  mg.working.harahara.entity.Utilisateur utilisateur) {
        HistoriquePrixVente h = new HistoriquePrixVente();
        h.setArticle(article);
        h.setUnite(unite);
        h.setAncienPrix(ancien);
        h.setNouveauPrix(nouveau);
        h.setCmup(cmup);
        h.setMotif(vide(motif));
        h.setUtilisateur(utilisateur);
        return h;
    }

    private static boolean memeMontant(BigDecimal a, BigDecimal b) {
        return a == null || b == null ? Objects.equals(a, b) : a.compareTo(b) == 0;
    }

    /**
     * Conditionnement d'achat : unite et contenance ensemble ou pas du tout,
     * jamais pour un produit fini (il n'est pas achete), jamais egal a l'unite de stock.
     */
    private void appliquerConditionnement(Article saisie, Article article) {
        Short uniteAchatId = saisie.getUniteAchat() == null ? null : saisie.getUniteAchat().getId();
        BigDecimal contenance = saisie.getQuantiteParUniteAchat();
        if (uniteAchatId == null && contenance == null) {
            article.setUniteAchat(null);
            article.setQuantiteParUniteAchat(null);
            return;
        }
        if (article.getType() == TypeArticle.PRODUIT_FINI) {
            throw new RegleMetierException("uniteAchat.id",
                    "Un produit fini n'est jamais acheté : il ne peut pas avoir de conditionnement d'achat");
        }
        if (uniteAchatId == null) {
            throw new RegleMetierException("uniteAchat.id", "Choisissez l'unité d'achat (ex. Paquet)");
        }
        if (contenance == null) {
            throw new RegleMetierException("quantiteParUniteAchat", "Indiquez la contenance du conditionnement");
        }
        Unite uniteAchat = referentielService.choisirUnite(uniteAchatId, article.getUniteAchat(), "uniteAchat.id");
        if (uniteAchat.getId().equals(article.getUnite().getId())) {
            throw new RegleMetierException("uniteAchat.id", "L'unité d'achat doit être différente de l'unité de stock");
        }
        article.setUniteAchat(uniteAchat);
        article.setQuantiteParUniteAchat(contenance);
    }

    /** Active / desactive : un article desactive n'est plus propose dans les nouvelles commandes. */
    @Transactional
    public Article basculerActif(Long id) {
        Article article = trouver(id);
        article.setActif(!article.isActif());
        return article;
    }

    /** Saute les numeros deja pris (reference saisie a la main avant la numerotation automatique). */
    private String nouvelleReference() {
        String reference;
        do {
            reference = numerotationService.prochaineReferenceArticle();
        } while (articleRepository.findByReferenceIgnoreCase(reference).isPresent());
        return reference;
    }

    private static String vide(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
