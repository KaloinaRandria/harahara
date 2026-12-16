package mg.working.harahara.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.ReceptionForm;
import mg.working.harahara.entity.CommandeAchat;
import mg.working.harahara.entity.LigneCommandeAchat;
import mg.working.harahara.entity.Reception;
import mg.working.harahara.entity.StatutReception;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.EntrepotService;
import mg.working.harahara.service.ReceptionService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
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

import java.security.Principal;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Bons de reception (BR) : vues receptions/br-liste, br-saisie, br-fiche. Saisie par un MAKER,
 * validation / rejet par un CHECKER. Les roles sont verifies ici, la regle « pas soi-meme » dans le service.
 */
@Controller
@RequestMapping("/achats/receptions")
@RequiredArgsConstructor
public class ReceptionController {

    private static final int TAILLE_PAGE = 20;
    private static final String SAISIE = "hasAnyRole('ADMIN','MAKER')";
    private static final String CONTROLE = "hasAnyRole('ADMIN','CHECKER')";

    private final ReceptionService receptionService;
    private final EntrepotService entrepotService;

    // ===================== Liste et fiche =====================

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(required = false) StatutReception statut,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by(Sort.Direction.DESC, "id"));
        model.addAttribute("page", receptionService.rechercher(q, statut, pageable));
        model.addAttribute("q", q);
        model.addAttribute("statut", statut);
        model.addAttribute("statuts", StatutReception.values());
        return "receptions/br-liste";
    }

    @GetMapping("/{id}")
    public String fiche(@PathVariable Long id, Model model) {
        model.addAttribute("reception", receptionService.trouverAvecDetails(id));
        return "receptions/br-fiche";
    }

    // ===================== Saisie (MAKER) =====================

    @GetMapping("/nouvelle")
    @PreAuthorize(SAISIE)
    public String nouvelle(@RequestParam Long commandeId, Model model, RedirectAttributes redirect) {
        try {
            return afficherFormulaire(receptionService.preparerNouvelle(commandeId), null, model);
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
            return "redirect:/achats/commandes/" + commandeId;
        }
    }

    @GetMapping("/{id}/modifier")
    @PreAuthorize(SAISIE)
    public String modifier(@PathVariable Long id, Principal principal, Model model, RedirectAttributes redirect) {
        Reception reception = receptionService.trouverAvecDetails(id);
        if (!reception.isModifiable()
                || !reception.getSaisiPar().getUsername().equalsIgnoreCase(principal.getName())) {
            redirect.addFlashAttribute("erreur", "Seul l'auteur peut modifier une réception, tant qu'elle n'est pas validée.");
            return "redirect:/achats/receptions/" + id;
        }
        return afficherFormulaire(receptionService.versFormulaire(id), reception, model);
    }

    @PostMapping("/enregistrer")
    @PreAuthorize(SAISIE)
    public String enregistrer(@Valid @ModelAttribute("form") ReceptionForm form,
                              BindingResult erreurs,
                              Principal principal,
                              Model model,
                              RedirectAttributes redirect) {
        Reception existante = form.getId() == null ? null : receptionService.trouverAvecDetails(form.getId());
        if (existante != null) {
            form.setCommandeId(existante.getCommande().getId());
        }
        if (erreurs.hasErrors()) {
            return afficherFormulaire(form, existante, model);
        }
        try {
            Reception reception = receptionService.enregistrer(form, principal.getName());
            redirect.addFlashAttribute("succes", "Réception " + reception.getNumero()
                    + " enregistrée. Elle doit maintenant être validée par une autre personne.");
            return "redirect:/achats/receptions/" + reception.getId();
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
            return afficherFormulaire(form, existante, model);
        } catch (ObjectOptimisticLockingFailureException e) {
            erreurs.reject("concurrence", "La réception a été modifiée entre-temps. Rechargez la page.");
            return afficherFormulaire(form, existante, model);
        }
    }

    @PostMapping("/{id}/supprimer")
    @PreAuthorize(SAISIE)
    public String supprimer(@PathVariable Long id, Principal principal, RedirectAttributes redirect) {
        Reception reception = receptionService.trouverAvecDetails(id);
        try {
            receptionService.supprimer(id, principal.getName());
            redirect.addFlashAttribute("succes", "Réception " + reception.getNumero() + " supprimée.");
            return "redirect:/achats/commandes/" + reception.getCommande().getId();
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La réception a été traitée entre-temps par quelqu'un d'autre.");
        }
        return "redirect:/achats/receptions/" + id;
    }

    // ===================== Controle (CHECKER) =====================

    @PostMapping("/{id}/valider")
    @PreAuthorize(CONTROLE)
    public String valider(@PathVariable Long id, Principal principal, RedirectAttributes redirect) {
        return controler(id, redirect, () -> receptionService.valider(id, principal.getName()),
                "validée : le stock et la commande sont à jour.");
    }

    @PostMapping("/{id}/rejeter")
    @PreAuthorize(CONTROLE)
    public String rejeter(@PathVariable Long id, @RequestParam(defaultValue = "") String motif,
                          Principal principal, RedirectAttributes redirect) {
        return controler(id, redirect, () -> receptionService.rejeter(id, motif, principal.getName()),
                "rejetée : l'auteur peut la corriger.");
    }

    private String controler(Long id, RedirectAttributes redirect, Supplier<Reception> action, String message) {
        try {
            Reception reception = action.get();
            redirect.addFlashAttribute("succes", "Réception " + reception.getNumero() + " " + message);
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La réception a été traitée entre-temps par quelqu'un d'autre.");
        }
        return "redirect:/achats/receptions/" + id;
    }

    // ===================== Donnees du formulaire =====================

    /** Article, unite et reste affiches viennent toujours de la commande en base, jamais du navigateur. */
    private String afficherFormulaire(ReceptionForm form, Reception existante, Model model) {
        CommandeAchat commande = receptionService.commandeAvecDetails(form.getCommandeId());
        model.addAttribute("form", form);
        model.addAttribute("reception", existante);
        model.addAttribute("commande", commande);
        model.addAttribute("entrepots", entrepotService.pourSaisie(existante == null ? null : existante.getEntrepot()));
        model.addAttribute("lignesCommande", commande.getLignes().stream()
                .collect(Collectors.toMap(LigneCommandeAchat::getId, Function.identity())));
        return "receptions/br-saisie";
    }
}
