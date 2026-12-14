package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.TypeArticle;
import mg.working.harahara.entity.Unite;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.ArticleRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ArticleService {

    private final ArticleRepository articleRepository;
    private final NumerotationService numerotationService;
    private final ReferentielService referentielService;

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

    /**
     * Cree l'article (id null) ou met a jour ses champs modifiables.
     * La reference est generee a la creation et ne change plus ensuite.
     */
    @Transactional
    public Article enregistrer(Article saisie) {
        Article article;
        if (saisie.getId() == null) {
            article = new Article();
            article.setReference(nouvelleReference());
        } else {
            article = trouver(saisie.getId());
        }
        article.setDesignation(saisie.getDesignation().trim());
        article.setType(saisie.getType());
        Short uniteId = saisie.getUnite() == null ? null : saisie.getUnite().getId();
        article.setUnite(referentielService.choisirUnite(uniteId, article.getUnite()));
        appliquerConditionnement(saisie, article);
        article.setDescription(vide(saisie.getDescription()));
        return articleRepository.save(article);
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
