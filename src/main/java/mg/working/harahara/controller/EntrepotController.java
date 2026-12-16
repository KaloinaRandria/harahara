package mg.working.harahara.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Entrepot;
import mg.working.harahara.exception.DoublonException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.EntrepotService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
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

/** Entrepots : consultation pour tous ceux qui voient le stock, gestion par ADMIN / GESTIONNAIRE_STOCK. */
@Controller
@RequestMapping("/stock/entrepots")
@RequiredArgsConstructor
public class EntrepotController {

    private static final int TAILLE_PAGE = 20;
    private static final String GESTION = "hasAnyRole('ADMIN','GESTIONNAIRE_STOCK')";
    private static final String VUE_SAISIE = "stock/entrepot-saisie";

    private final EntrepotService entrepotService;

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = FiltreStatut.ACTIFS) String statut,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE,
                Sort.by(Sort.Direction.DESC, "principal").and(Sort.by("nom")));
        model.addAttribute("page", entrepotService.rechercher(q, FiltreStatut.versBooleen(statut), pageable));
        model.addAttribute("syntheses", entrepotService.syntheses());
        model.addAttribute("q", q);
        model.addAttribute("statut", statut);
        return "stock/entrepot-liste";
    }

    @GetMapping("/nouveau")
    @PreAuthorize(GESTION)
    public String nouveau(Model model) {
        model.addAttribute("entrepot", new Entrepot());
        return VUE_SAISIE;
    }

    @GetMapping("/{id}/modifier")
    @PreAuthorize(GESTION)
    public String modifier(@PathVariable Long id, Model model) {
        model.addAttribute("entrepot", entrepotService.trouver(id));
        return VUE_SAISIE;
    }

    @PostMapping("/enregistrer")
    @PreAuthorize(GESTION)
    public String enregistrer(@Valid @ModelAttribute("entrepot") Entrepot entrepot, BindingResult erreurs,
                              RedirectAttributes redirect) {
        if (erreurs.hasErrors()) {
            return VUE_SAISIE;
        }
        try {
            Entrepot enregistre = entrepotService.enregistrer(entrepot);
            redirect.addFlashAttribute("succes", "Entrepôt « " + enregistre.getNom() + " » enregistré.");
            return "redirect:/stock/entrepots";
        } catch (DoublonException e) {
            erreurs.rejectValue(e.getChamp(), "doublon", e.getMessage());
            return VUE_SAISIE;
        }
    }

    @PostMapping("/{id}/principal")
    @PreAuthorize(GESTION)
    public String definirPrincipal(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            Entrepot entrepot = entrepotService.definirPrincipal(id);
            redirect.addFlashAttribute("succes", "« " + entrepot.getNom()
                    + " » est l'entrepôt principal : il est proposé par défaut dans les saisies.");
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        }
        return "redirect:/stock/entrepots";
    }

    @PostMapping("/{id}/statut")
    @PreAuthorize(GESTION)
    public String basculerStatut(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            Entrepot entrepot = entrepotService.basculerActif(id);
            redirect.addFlashAttribute("succes", "Entrepôt « " + entrepot.getNom() + " »"
                    + (entrepot.isActif() ? " réactivé." : " désactivé."));
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        }
        return "redirect:/stock/entrepots?statut=tous";
    }
}
