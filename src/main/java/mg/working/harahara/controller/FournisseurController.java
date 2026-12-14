package mg.working.harahara.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Fournisseur;
import mg.working.harahara.exception.DoublonException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.FournisseurService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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

@Controller
@RequestMapping("/achats/fournisseurs")
@RequiredArgsConstructor
public class FournisseurController {

    private static final int TAILLE_PAGE = 20;
    private static final String VUE_SAISIE = "fournisseurs/fournisseur-saisie";

    private final FournisseurService fournisseurService;

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = FiltreStatut.ACTIFS) String statut,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by("nom"));
        model.addAttribute("page", fournisseurService.rechercher(q, FiltreStatut.versBooleen(statut), pageable));
        model.addAttribute("q", q);
        model.addAttribute("statut", statut);
        return "fournisseurs/fournisseur-liste";
    }

    @GetMapping("/nouveau")
    public String nouveau(Model model) {
        model.addAttribute("fournisseur", new Fournisseur());
        return VUE_SAISIE;
    }

    @GetMapping("/{id}/modifier")
    public String modifier(@PathVariable Long id, Model model) {
        model.addAttribute("fournisseur", fournisseurService.trouver(id));
        return VUE_SAISIE;
    }

    @PostMapping("/enregistrer")
    public String enregistrer(@Valid @ModelAttribute("fournisseur") Fournisseur fournisseur,
                              BindingResult erreurs,
                              RedirectAttributes redirect) {
        if (erreurs.hasErrors()) {
            return VUE_SAISIE;
        }
        try {
            Fournisseur enregistre = fournisseurService.enregistrer(fournisseur);
            redirect.addFlashAttribute("succes", "Fournisseur « " + enregistre.getNom() + " » enregistré.");
            return "redirect:/achats/fournisseurs";
        } catch (DoublonException e) {
            erreurs.rejectValue(e.getChamp(), "doublon", e.getMessage());
            return VUE_SAISIE;
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
            return VUE_SAISIE;
        }
    }

    @PostMapping("/{id}/statut")
    public String basculerStatut(@PathVariable Long id, RedirectAttributes redirect) {
        Fournisseur fournisseur = fournisseurService.basculerActif(id);
        redirect.addFlashAttribute("succes", "Fournisseur « " + fournisseur.getNom() + " »"
                + (fournisseur.isActif() ? " réactivé." : " désactivé."));
        return "redirect:/achats/fournisseurs?statut=tous";
    }
}
