package mg.working.harahara.controller;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.LigneNomenclatureForm;
import mg.working.harahara.dto.NomenclatureForm;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.LigneNomenclature;
import mg.working.harahara.entity.Nomenclature;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.ArticleService;
import mg.working.harahara.service.NomenclatureService;
import mg.working.harahara.service.StockService;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.SmartValidator;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Recettes des produits finis (ADMIN et GESTIONNAIRE_STOCK, par l'URL /fabrication). */
@Controller
@RequestMapping("/fabrication/nomenclatures")
@RequiredArgsConstructor
public class NomenclatureController {

    private final NomenclatureService nomenclatureService;
    private final ArticleService articleService;
    private final StockService stockService;
    private final SmartValidator validator;

    @GetMapping
    public String liste(Model model) {
        List<Nomenclature> nomenclatures = nomenclatureService.lister();
        model.addAttribute("nomenclatures", nomenclatures);
        model.addAttribute("couts", nomenclatureService.coutsEstimes(nomenclatures));
        model.addAttribute("sansNomenclature", produitsSansNomenclature(nomenclatures));
        return "fabrication/nomenclature-liste";
    }

    @GetMapping("/nouvelle")
    public String nouvelle(@RequestParam(required = false) Long articleId, Model model) {
        NomenclatureForm form = new NomenclatureForm();
        form.setArticleId(articleId);
        form.getLignes().add(new LigneNomenclatureForm());
        return afficherFormulaire(form, null, model);
    }

    @GetMapping("/{id}/modifier")
    public String modifier(@PathVariable Long id, Model model) {
        Nomenclature nomenclature = nomenclatureService.trouverAvecDetails(id);
        return afficherFormulaire(nomenclatureService.versFormulaire(nomenclature), nomenclature, model);
    }

    /** Lien depuis la fiche article : la recette du produit, ou sa creation. */
    @GetMapping("/article/{articleId}")
    public String pourArticle(@PathVariable Long articleId) {
        return nomenclatureService.idParArticle(articleId)
                .map(id -> "redirect:/fabrication/nomenclatures/" + id + "/modifier")
                .orElse("redirect:/fabrication/nomenclatures/nouvelle?articleId=" + articleId);
    }

    @PostMapping("/enregistrer")
    public String enregistrer(@ModelAttribute("form") NomenclatureForm form, BindingResult erreurs,
                              Principal principal, Model model, RedirectAttributes redirect) {
        // Les lignes vides ne sont pas des erreurs : on les ignore avant de valider
        form.retirerLignesVides();
        Nomenclature existante = form.getId() == null ? null : nomenclatureService.trouverAvecDetails(form.getId());
        if (existante != null) {
            form.setArticleId(existante.getArticle().getId());
        }
        validator.validate(form, erreurs);
        if (erreurs.hasErrors()) {
            return afficherFormulaire(form, existante, model);
        }
        try {
            Nomenclature nomenclature = nomenclatureService.enregistrer(form, principal.getName());
            redirect.addFlashAttribute("succes", "Nomenclature de « " + nomenclature.getArticle().getDesignation()
                    + " » enregistrée. Elle s'applique aux prochains ordres de fabrication.");
            return "redirect:/fabrication/nomenclatures";
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
            return afficherFormulaire(form, existante, model);
        } catch (ObjectOptimisticLockingFailureException e) {
            erreurs.reject("concurrence", "La nomenclature a été modifiée entre-temps. Rechargez la page.");
            return afficherFormulaire(form, existante, model);
        }
    }

    private String afficherFormulaire(NomenclatureForm form, Nomenclature existante, Model model) {
        // matieres actives + celles deja dans la recette, meme desactivees depuis
        List<Article> matieres = new ArrayList<>(articleService.listerConsommables());
        if (existante != null) {
            existante.getLignes().stream().map(LigneNomenclature::getArticle)
                    .filter(a -> matieres.stream().noneMatch(x -> x.getId().equals(a.getId())))
                    .forEach(matieres::add);
        }
        matieres.sort(Comparator.comparing(Article::getDesignation, String.CASE_INSENSITIVE_ORDER));
        model.addAttribute("form", form);
        model.addAttribute("nomenclature", existante);
        model.addAttribute("produits", existante != null ? List.of(existante.getArticle())
                : produitsSansNomenclature(nomenclatureService.lister()));
        model.addAttribute("matieres", matieres);
        model.addAttribute("cmups", stockService.cmups(matieres.stream().map(Article::getId).toList()));
        return "fabrication/nomenclature-saisie";
    }

    private List<Article> produitsSansNomenclature(List<Nomenclature> nomenclatures) {
        Set<Long> couverts = nomenclatures.stream().map(n -> n.getArticle().getId()).collect(Collectors.toSet());
        return articleService.listerProduitsFinis().stream().filter(a -> !couverts.contains(a.getId())).toList();
    }
}
