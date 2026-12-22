package mg.working.harahara.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import mg.working.harahara.service.Montants;
import mg.working.harahara.service.ReferentielService;
import mg.working.harahara.service.PaiementFournisseurService;
import mg.working.harahara.entity.SoldeFournisseur;
import mg.working.harahara.entity.PaiementFournisseur;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.CommandeAchatForm;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.LigneCommandeForm;
import mg.working.harahara.dto.Periode;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.CommandeAchat;
import mg.working.harahara.entity.Fournisseur;
import mg.working.harahara.entity.StatutCommande;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.ArticleService;
import mg.working.harahara.service.CommandeAchatService;
import mg.working.harahara.service.FournisseurService;
import mg.working.harahara.service.ReceptionService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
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

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

/** Bons de commande (BC) : vues commandes/bc-liste, bc-saisie, bc-fiche. */
@Controller
@RequestMapping("/achats/commandes")
@RequiredArgsConstructor
public class CommandeAchatController {

    private static final int TAILLE_PAGE = 20;

    private final CommandeAchatService commandeService;
    private final FournisseurService fournisseurService;
    private final ArticleService articleService;
    private final ReceptionService receptionService;
    private final PaiementFournisseurService paiementService;
    private final ReferentielService referentielService;
    private final SmartValidator validator;

    // ===================== Liste et fiche =====================

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(required = false) StatutCommande statut,
                        @RequestParam(required = false) Long fournisseurId,
                        @RequestParam(defaultValue = "false") boolean retard,
                        @RequestParam(required = false) Periode periode,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE,
                Sort.by(Sort.Direction.DESC, "dateCommande").and(Sort.by(Sort.Direction.DESC, "id")));
        // par defaut : toutes les dates (filtre sur la date de commande)
        FiltrePeriode filtre = FiltrePeriode.resoudre(periode, du, au, Periode.TOUT, FiltrePeriode.LISTE);
        model.addAttribute("page", commandeService.rechercher(q, statut, fournisseurId, retard, filtre, pageable));
        model.addAttribute("filtre", filtre);
        model.addAttribute("q", q);
        model.addAttribute("statut", statut);
        model.addAttribute("fournisseurId", fournisseurId);
        model.addAttribute("retard", retard);
        model.addAttribute("statuts", StatutCommande.values());
        model.addAttribute("fournisseurs", fournisseurService.listerActifs());
        return "commandes/bc-liste";
    }

    @GetMapping("/{id}")
    public String fiche(@PathVariable Long id, Model model) {
        CommandeAchat commande = commandeService.trouverAvecDetails(id);
        // taux fige sur la commande (le parametre global a pu changer depuis)
        BigDecimal tauxTva = commande.getTauxTva();
        model.addAttribute("commande", commande);
        model.addAttribute("modifiable", commandeService.estModifiable(commande));
        model.addAttribute("annulable", commandeService.estAnnulable(commande));
        model.addAttribute("receptions", receptionService.listerPourCommande(id));
        model.addAttribute("receptionEnAttente", receptionService.aUneReceptionEnAttente(id));
        model.addAttribute("tauxTva", tauxTva);
        model.addAttribute("montantTva", commande.montantTva(tauxTva));
        if (commande.getStatut() != StatutCommande.BROUILLON) {
            SoldeFournisseur solde = paiementService.solde(commande);
            model.addAttribute("solde", solde);
            model.addAttribute("plafondPaiement", commande.isPayable() ? paiementService.plafond(commande, solde) : BigDecimal.ZERO);
            model.addAttribute("paiements", paiementService.lister(id));
            model.addAttribute("modes", referentielService.modesPaiement());
            model.addAttribute("aujourdhui", LocalDate.now());
        }
        return "commandes/bc-fiche";
    }

    // ===================== Saisie =====================

    @GetMapping("/nouvelle")
    public String nouvelle(Model model) {
        CommandeAchatForm form = new CommandeAchatForm();
        form.getLignes().add(new LigneCommandeForm());
        return afficherFormulaire(form, null, model);
    }

    @GetMapping("/{id}/modifier")
    public String modifier(@PathVariable Long id, Model model, RedirectAttributes redirect) {
        CommandeAchat commande = commandeService.trouverAvecDetails(id);
        if (!commandeService.estModifiable(commande)) {
            redirect.addFlashAttribute("erreur", "Cette commande n'est plus modifiable.");
            return "redirect:/achats/commandes/" + id;
        }
        return afficherFormulaire(commandeService.versFormulaire(commande), commande, model);
    }

    @PostMapping("/enregistrer")
    public String enregistrer(@ModelAttribute("form") CommandeAchatForm form,
                              BindingResult erreurs,
                              Principal principal,
                              Model model,
                              RedirectAttributes redirect) {
        // Les lignes vides ne sont pas des erreurs : on les ignore avant de valider
        form.retirerLignesVides();
        validator.validate(form, erreurs);

        CommandeAchat existante = form.getId() == null ? null : commandeService.trouverAvecDetails(form.getId());
        if (erreurs.hasErrors()) {
            return afficherFormulaire(form, existante, model);
        }
        try {
            CommandeAchat commande = form.getId() == null
                    ? commandeService.creer(form, principal.getName())
                    : commandeService.modifier(form.getId(), form);
            redirect.addFlashAttribute("succes", "Commande " + commande.getNumero() + " enregistrée.");
            return "redirect:/achats/commandes/" + commande.getId();
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
            return afficherFormulaire(form, existante, model);
        } catch (ObjectOptimisticLockingFailureException e) {
            erreurs.reject("concurrence", "La commande a été modifiée par un autre utilisateur. Rechargez la page.");
            return afficherFormulaire(form, existante, model);
        }
    }

    // ===================== Changements de statut =====================

    @PostMapping("/{id}/passer")
    public String passer(@PathVariable Long id, RedirectAttributes redirect) {
        String vue = changerStatut(id, redirect, () -> commandeService.passer(id), "passée au fournisseur");
        if (redirect.getFlashAttributes().containsKey("succes")) {
            // plafond fournisseur : simple alerte, la commande est passee
            String alerte = commandeService.alertePlafond(commandeService.trouverAvecDetails(id));
            if (alerte != null) {
                redirect.addFlashAttribute("avertissement", alerte);
            }
        }
        return vue;
    }

    // ===================== Paiements fournisseur =====================

    @PostMapping("/{id}/paiements")
    public String payer(@PathVariable Long id,
                        @RequestParam(required = false) BigDecimal montant,
                        @RequestParam(required = false) Short mode,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                        @RequestParam(defaultValue = "") String reference,
                        Principal principal, RedirectAttributes redirect) {
        try {
            PaiementFournisseur p = paiementService.enregistrer(id, date, montant, mode, reference, principal.getName());
            redirect.addFlashAttribute("succes", "Paiement de " + Montants.ariary(p.getMontant()) + " ("
                    + p.getMode().getLibelle() + ") enregistré.");
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La commande a été modifiée entre-temps. Réessayez.");
        }
        return "redirect:/achats/commandes/" + id;
    }

    @PostMapping("/paiements/{paiementId}/annuler")
    @PreAuthorize("hasRole('ADMIN')")
    public String annulerPaiement(@PathVariable Long paiementId, @RequestParam(defaultValue = "") String motif,
                                  Principal principal, RedirectAttributes redirect) {
        Long commandeId = paiementService.commandeDe(paiementId);
        try {
            paiementService.annuler(paiementId, motif, principal.getName());
            redirect.addFlashAttribute("succes", "Paiement annulé : le reste à payer a été recalculé.");
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La commande a été modifiée entre-temps. Réessayez.");
        }
        return "redirect:/achats/commandes/" + commandeId;
    }

    @PostMapping("/{id}/annuler")
    public String annuler(@PathVariable Long id, RedirectAttributes redirect) {
        return changerStatut(id, redirect, () -> commandeService.annuler(id), "annulée");
    }

    @PostMapping("/{id}/cloturer")
    public String cloturer(@PathVariable Long id, RedirectAttributes redirect) {
        return changerStatut(id, redirect, () -> commandeService.cloturer(id), "clôturée (le reste ne sera pas livré)");
    }

    private String changerStatut(Long id, RedirectAttributes redirect, Supplier<CommandeAchat> action, String libelle) {
        try {
            CommandeAchat commande = action.get();
            redirect.addFlashAttribute("succes", "Commande " + commande.getNumero() + " " + libelle + ".");
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La commande a été modifiée entre-temps. Réessayez.");
        }
        return "redirect:/achats/commandes/" + id;
    }

    // ===================== Donnees du formulaire =====================

    /**
     * Listes deroulantes : elements actifs et achetables + ceux deja utilises par la commande
     * (un fournisseur ou un article desactive depuis reste affiche sur ses anciennes commandes).
     */
    private String afficherFormulaire(CommandeAchatForm form, CommandeAchat existante, Model model) {
        List<Fournisseur> fournisseurs = new ArrayList<>(fournisseurService.listerActifs());
        List<Article> articles = new ArrayList<>(articleService.listerAchetables());
        if (existante != null) {
            if (!existante.getFournisseur().isActif()) {
                fournisseurs.add(existante.getFournisseur());
            }
            existante.getLignes().stream().map(l -> l.getArticle())
                    .filter(a -> articles.stream().noneMatch(x -> x.getId().equals(a.getId())))
                    .forEach(articles::add);
        }
        articles.sort(Comparator.comparing(Article::getDesignation, String.CASE_INSENSITIVE_ORDER));

        model.addAttribute("form", form);
        model.addAttribute("commande", existante);
        model.addAttribute("fournisseurs", fournisseurs);
        model.addAttribute("articles", articles);
        return "commandes/bc-saisie";
    }
}
