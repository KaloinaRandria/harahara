package mg.working.harahara.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.TypeArticle;
import mg.working.harahara.entity.Unite;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.ArticleService;
import mg.working.harahara.service.Nombres;
import mg.working.harahara.service.ReferentielService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.List;

@Controller
@RequestMapping("/articles")
@RequiredArgsConstructor
public class ArticleController {

    private static final int TAILLE_PAGE = 20;

    private final ArticleService articleService;
    private final ReferentielService referentielService;

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(required = false) TypeArticle type,
                        @RequestParam(defaultValue = FiltreStatut.ACTIFS) String statut,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by("reference"));
        model.addAttribute("page", articleService.rechercher(q, type, FiltreStatut.versBooleen(statut), pageable));
        model.addAttribute("q", q);
        model.addAttribute("type", type);
        model.addAttribute("statut", statut);
        model.addAttribute("types", TypeArticle.values());
        return "articles/article-liste";
    }

    @GetMapping("/nouveau")
    public String nouveau(Model model) {
        Article article = new Article();
        article.setType(TypeArticle.MATIERE_PREMIERE);
        article.setUnite(new Unite());
        article.setUniteAchat(new Unite());
        return formulaire(article, model);
    }

    @GetMapping("/{id}/modifier")
    public String modifier(@PathVariable Long id, Model model) {
        Article article = articleService.trouver(id);
        if (article.getUniteAchat() == null) {
            article.setUniteAchat(new Unite()); // champ « aucun conditionnement » du formulaire
        }
        // affichage 100 et non 100.000 (objet detache : rien n'est enregistre ici)
        article.setQuantiteParUniteAchat(Nombres.sansZeros(article.getQuantiteParUniteAchat()));
        article.setPrixVenteHt(Nombres.sansZeros(article.getPrixVenteHt()));
        article.setPrixVenteConditionnementHt(Nombres.sansZeros(article.getPrixVenteConditionnementHt()));
        return formulaire(article, model);
    }

    @PostMapping("/enregistrer")
    public String enregistrer(@Valid @ModelAttribute("article") Article article,
                              BindingResult erreurs,
                              Authentication authentification,
                              Model model,
                              RedirectAttributes redirect) {
        if (!peutFixerPrix(authentification)) {
            // champs de prix desactives pour un non-ADMIN : on garde (et reaffiche) les prix actuels
            Article existant = article.getId() == null ? null : articleService.trouver(article.getId());
            article.setPrixVenteHt(existant == null ? null : Nombres.sansZeros(existant.getPrixVenteHt()));
            article.setPrixVenteConditionnementHt(existant == null ? null
                    : Nombres.sansZeros(existant.getPrixVenteConditionnementHt()));
        }
        if (erreurs.hasErrors()) {
            return listesSaisie(article, model);
        }
        try {
            Article enregistre = articleService.enregistrer(article, authentification.getName(),
                    peutFixerPrix(authentification));
            redirect.addFlashAttribute("succes", "Article " + enregistre.getReference() + " enregistré.");
            return "redirect:/articles";
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
            return listesSaisie(article, model);
        }
    }

    @PostMapping("/{id}/statut")
    public String basculerStatut(@PathVariable Long id, RedirectAttributes redirect) {
        Article article = articleService.basculerActif(id);
        redirect.addFlashAttribute("succes", "Article " + article.getReference()
                + (article.isActif() ? " réactivé." : " désactivé."));
        return "redirect:/articles?statut=tous";
    }

    /** Seul l'ADMIN fixe les prix de vente ; les autres voient les prix sans pouvoir les changer. */
    private static boolean peutFixerPrix(Authentication authentification) {
        return authentification.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    private String formulaire(Article article, Model model) {
        model.addAttribute("article", article);
        return listesSaisie(article, model);
    }

    /** Unites proposees : les actives, plus celles deja portees par l'article si elles ont ete desactivees. */
    private String listesSaisie(Article article, Model model) {
        Article existant = article.getId() == null ? null : articleService.trouver(article.getId());
        List<Unite> unites = new ArrayList<>(referentielService.unites(existant == null ? null : existant.getUnite()));
        if (existant != null && existant.getUniteAchat() != null && !existant.getUniteAchat().isActif()
                && unites.stream().noneMatch(u -> u.getId().equals(existant.getUniteAchat().getId()))) {
            unites.add(existant.getUniteAchat());
        }
        if (article.getUniteAchat() == null) {
            article.setUniteAchat(new Unite());
        }
        model.addAttribute("unites", unites);
        model.addAttribute("historiquePrix", existant == null ? List.of() : articleService.historiquePrix(existant.getId()));

        model.addAttribute("types", TypeArticle.values());
        return "articles/article-saisie";
    }
}
