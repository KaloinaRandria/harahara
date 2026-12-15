package mg.working.harahara.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Ouvrier;
import mg.working.harahara.exception.DoublonException;
import mg.working.harahara.service.OuvrierService;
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
@RequestMapping("/fabrication/ouvriers")
@RequiredArgsConstructor
public class OuvrierController {

    private static final int TAILLE_PAGE = 20;
    private static final String VUE_SAISIE = "fabrication/ouvrier-saisie";

    private final OuvrierService ouvrierService;

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = FiltreStatut.ACTIFS) String statut,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by("nom"));
        model.addAttribute("page", ouvrierService.rechercher(q, FiltreStatut.versBooleen(statut), pageable));
        model.addAttribute("q", q);
        model.addAttribute("statut", statut);
        return "fabrication/ouvrier-liste";
    }

    @GetMapping("/nouveau")
    public String nouveau(Model model) {
        model.addAttribute("ouvrier", new Ouvrier());
        return VUE_SAISIE;
    }

    @GetMapping("/{id}/modifier")
    public String modifier(@PathVariable Long id, Model model) {
        model.addAttribute("ouvrier", ouvrierService.trouver(id));
        return VUE_SAISIE;
    }

    @PostMapping("/enregistrer")
    public String enregistrer(@Valid @ModelAttribute("ouvrier") Ouvrier ouvrier, BindingResult erreurs,
                              RedirectAttributes redirect) {
        if (erreurs.hasErrors()) {
            return VUE_SAISIE;
        }
        try {
            Ouvrier enregistre = ouvrierService.enregistrer(ouvrier);
            redirect.addFlashAttribute("succes", "Ouvrier « " + enregistre.getNom() + " » enregistré.");
            return "redirect:/fabrication/ouvriers";
        } catch (DoublonException e) {
            erreurs.rejectValue(e.getChamp(), "doublon", e.getMessage());
            return VUE_SAISIE;
        }
    }

    @PostMapping("/{id}/statut")
    public String basculerStatut(@PathVariable Long id, RedirectAttributes redirect) {
        Ouvrier ouvrier = ouvrierService.basculerActif(id);
        redirect.addFlashAttribute("succes", "Ouvrier « " + ouvrier.getNom() + " »"
                + (ouvrier.isActif() ? " réactivé." : " désactivé."));
        return "redirect:/fabrication/ouvriers?statut=tous";
    }
}
