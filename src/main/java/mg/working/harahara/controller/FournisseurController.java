package mg.working.harahara.controller;

import java.util.stream.Collectors;
import java.util.List;
import java.time.LocalDate;
import java.math.BigDecimal;
import mg.working.harahara.service.DetteFournisseurService;
import mg.working.harahara.dto.DetteFournisseur;
import mg.working.harahara.dto.DetteCommande;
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
    private final DetteFournisseurService detteService;

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = FiltreStatut.ACTIFS) String statut,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by("nom"));
        model.addAttribute("page", fournisseurService.rechercher(q, FiltreStatut.versBooleen(statut), pageable));
        model.addAttribute("q", q);
        model.addAttribute("statut", statut);
        // colonne « Doit » : reste a payer de chaque fournisseur, en une requete
        model.addAttribute("restes", detteService.dettes().stream()
                .collect(Collectors.toMap(DetteFournisseur::fournisseurId, DetteFournisseur::reste)));
        return "fournisseurs/fournisseur-liste";
    }

    /** Dettes fournisseurs : par fournisseur, reste a payer, plus ancienne echeance, retard, plafond. */
    @GetMapping("/dettes")
    public String dettes(Model model) {
        List<DetteFournisseur> dettes = detteService.dettes();
        model.addAttribute("dettes", dettes);
        model.addAttribute("total", dettes.stream().map(DetteFournisseur::reste).reduce(BigDecimal.ZERO, BigDecimal::add));
        model.addAttribute("retard", dettes.stream().map(DetteFournisseur::retard).reduce(BigDecimal.ZERO, BigDecimal::add));
        model.addAttribute("aujourdhui", LocalDate.now());
        return "fournisseurs/dette-liste";
    }

    /** Fiche fournisseur : conditions, encours, commandes non soldees, derniers paiements. */
    @GetMapping("/{id}")
    public String fiche(@PathVariable Long id, Model model) {
        List<DetteCommande> commandes = detteService.commandesNonSoldees(id);
        model.addAttribute("fournisseur", fournisseurService.trouver(id));
        model.addAttribute("commandes", commandes);
        model.addAttribute("encours", commandes.stream().map(DetteCommande::reste).reduce(BigDecimal.ZERO, BigDecimal::add));
        model.addAttribute("retard", commandes.stream().map(DetteCommande::retard).reduce(BigDecimal.ZERO, BigDecimal::add));
        model.addAttribute("paiements", detteService.derniersPaiements(id));
        model.addAttribute("aujourdhui", LocalDate.now());
        return "fournisseurs/fournisseur-fiche";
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
