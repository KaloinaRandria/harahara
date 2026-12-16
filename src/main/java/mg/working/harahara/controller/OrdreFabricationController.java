package mg.working.harahara.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.ClotureFabricationForm;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.OrdreFabricationForm;
import mg.working.harahara.dto.Periode;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.LigneOrdreFabrication;
import mg.working.harahara.entity.MotifEcart;
import mg.working.harahara.entity.Nomenclature;
import mg.working.harahara.entity.OrdreFabrication;
import mg.working.harahara.entity.Ouvrier;
import mg.working.harahara.entity.StatutFabrication;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.EntrepotService;
import mg.working.harahara.service.NomenclatureService;
import mg.working.harahara.service.OrdreFabricationService;
import mg.working.harahara.service.OuvrierService;
import mg.working.harahara.service.ReferentielService;
import mg.working.harahara.service.StockService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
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

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/fabrication/ordres")
@RequiredArgsConstructor
public class OrdreFabricationController {

    private static final int TAILLE_PAGE = 20;
    private static final String SAISIE = "hasAnyRole('ADMIN','MAKER')";
    private static final String CONTROLE = "hasAnyRole('ADMIN','CHECKER')";

    private final OrdreFabricationService ordreService;
    private final NomenclatureService nomenclatureService;
    private final OuvrierService ouvrierService;
    private final ReferentielService referentielService;
    private final StockService stockService;
    private final EntrepotService entrepotService;

    // ===================== Liste et fiche =====================

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(required = false) StatutFabrication statut,
                        @RequestParam(defaultValue = "false") boolean aValider,
                        @RequestParam(required = false) Periode periode,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE,
                Sort.by(Sort.Direction.DESC, "dateOrdre").and(Sort.by(Sort.Direction.DESC, "id")));
        FiltrePeriode filtre = FiltrePeriode.resoudre(periode, du, au, Periode.TOUT, FiltrePeriode.LISTE);
        model.addAttribute("page", ordreService.rechercher(q, statut, aValider, filtre, pageable));
        model.addAttribute("filtre", filtre);
        model.addAttribute("q", q);
        model.addAttribute("statut", statut);
        model.addAttribute("aValider", aValider);
        model.addAttribute("statuts", StatutFabrication.values());
        return "fabrication/of-liste";
    }

    @GetMapping("/{id}")
    public String fiche(@PathVariable Long id, Model model) {
        OrdreFabrication ordre = ordreService.trouverAvecDetails(id);
        model.addAttribute("ordre", ordre);
        model.addAttribute("disponibles", stockService.disponiblesParEntrepot(
                        ordre.getLignes().stream().map(l -> l.getArticle().getId()).toList())
                .getOrDefault(ordre.getEntrepot().getId(), Map.of()));
        return "fabrication/of-fiche";
    }

    // ===================== Ordre et remise des matieres (MAKER) =====================

    @GetMapping("/nouveau")
    @PreAuthorize(SAISIE)
    public String nouveau(Model model) {
        OrdreFabricationForm form = new OrdreFabricationForm();
        form.setEntrepotId(entrepotService.principal().getId());
        return afficherFormulaire(form, null, model);
    }

    @GetMapping("/{id}/modifier")
    @PreAuthorize(SAISIE)
    public String modifier(@PathVariable Long id, Principal principal, Model model, RedirectAttributes redirect) {
        OrdreFabrication ordre = ordreService.trouverAvecDetails(id);
        if (!ordre.getStatut().isAvantRemise()
                || !ordre.getCreePar().getUsername().equalsIgnoreCase(principal.getName())) {
            redirect.addFlashAttribute("erreur", "Seul l'auteur peut modifier un ordre, tant que les matières ne sont pas sorties.");
            return "redirect:/fabrication/ordres/" + id;
        }
        return afficherFormulaire(ordreService.versFormulaire(ordre), ordre, model);
    }

    @PostMapping("/enregistrer")
    @PreAuthorize(SAISIE)
    public String enregistrer(@Valid @ModelAttribute("form") OrdreFabricationForm form, BindingResult erreurs,
                              @RequestParam(defaultValue = "false") boolean envoyer,
                              Principal principal, Model model, RedirectAttributes redirect) {
        OrdreFabrication existant = form.getId() == null ? null : ordreService.trouverAvecDetails(form.getId());
        if (erreurs.hasErrors()) {
            return afficherFormulaire(form, existant, model);
        }
        try {
            OrdreFabrication ordre = ordreService.enregistrer(form, principal.getName(), envoyer);
            redirect.addFlashAttribute("succes", "Ordre " + ordre.getNumero() + (envoyer
                    ? " envoyé en contrôle : les matières sortiront après validation par une autre personne."
                    : " enregistré en brouillon."));
            return "redirect:/fabrication/ordres/" + ordre.getId();
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
            return afficherFormulaire(form, existant, model);
        } catch (ObjectOptimisticLockingFailureException e) {
            erreurs.reject("concurrence", "L'ordre a été modifié entre-temps. Rechargez la page.");
            return afficherFormulaire(form, existant, model);
        }
    }

    @PostMapping("/{id}/envoyer")
    @PreAuthorize(SAISIE)
    public String envoyer(@PathVariable Long id, Principal principal, RedirectAttributes redirect) {
        return agir(id, redirect, () -> ordreService.envoyer(id, principal.getName()),
                o -> "envoyé en contrôle : les matières sortiront après validation par une autre personne.");
    }

    @PostMapping("/{id}/annuler")
    @PreAuthorize(SAISIE)
    public String annuler(@PathVariable Long id, Principal principal, RedirectAttributes redirect) {
        return agir(id, redirect, () -> ordreService.annuler(id, principal.getName()), o -> "annulé.");
    }

    // ===================== Retour de l'ouvrier (MAKER) =====================

    @GetMapping("/{id}/cloture")
    @PreAuthorize(SAISIE)
    public String cloture(@PathVariable Long id, Principal principal, Model model, RedirectAttributes redirect) {
        OrdreFabrication ordre = ordreService.trouverAvecDetails(id);
        try {
            ordreService.verifierCloturable(ordre, principal.getName());
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
            return "redirect:/fabrication/ordres/" + id;
        }
        return afficherCloture(ordreService.versFormulaireCloture(ordre), ordre, model);
    }

    @PostMapping("/{id}/cloture")
    @PreAuthorize(SAISIE)
    public String enregistrerCloture(@PathVariable Long id, @Valid @ModelAttribute("form") ClotureFabricationForm form,
                                     BindingResult erreurs, Principal principal, Model model,
                                     RedirectAttributes redirect) {
        if (erreurs.hasErrors()) {
            return afficherCloture(form, ordreService.trouverAvecDetails(id), model);
        }
        try {
            OrdreFabrication ordre = ordreService.saisirCloture(id, form, principal.getName());
            redirect.addFlashAttribute("succes", "Retour de l'ordre " + ordre.getNumero()
                    + " enregistré. Il doit maintenant être validé par une autre personne.");
            return "redirect:/fabrication/ordres/" + id;
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
        } catch (ObjectOptimisticLockingFailureException e) {
            erreurs.reject("concurrence", "L'ordre a été modifié entre-temps. Rechargez la page.");
        }
        return afficherCloture(form, ordreService.trouverAvecDetails(id), model);
    }

    // ===================== Controle (CHECKER) =====================

    @PostMapping("/{id}/valider")
    @PreAuthorize(CONTROLE)
    public String valider(@PathVariable Long id, @RequestParam Long version, Principal principal,
                          RedirectAttributes redirect) {
        return agir(id, redirect, () -> ordreService.valider(id, version, principal.getName()),
                o -> o.getStatut() == StatutFabrication.TERMINE
                        ? "terminé : produits finis et matières rendues sont entrés en stock."
                        : "en cours : les matières sont sorties du stock.");
    }

    @PostMapping("/{id}/refuser")
    @PreAuthorize(CONTROLE)
    public String refuser(@PathVariable Long id, @RequestParam Long version,
                          @RequestParam(defaultValue = "") String motif, Principal principal,
                          RedirectAttributes redirect) {
        return agir(id, redirect, () -> ordreService.refuser(id, version, motif, principal.getName()),
                o -> "refusé : l'auteur peut corriger.");
    }

    private String agir(Long id, RedirectAttributes redirect, Supplier<OrdreFabrication> action,
                        Function<OrdreFabrication, String> message) {
        try {
            OrdreFabrication ordre = action.get();
            redirect.addFlashAttribute("succes", "Ordre " + ordre.getNumero() + " " + message.apply(ordre));
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "L'ordre a été traité entre-temps par quelqu'un d'autre.");
        }
        return "redirect:/fabrication/ordres/" + id;
    }

    // ===================== Donnees des formulaires =====================

    private String afficherFormulaire(OrdreFabricationForm form, OrdreFabrication existant, Model model) {
        List<Ouvrier> ouvriers = new ArrayList<>(ouvrierService.listerActifs());
        Map<Long, List<Map<String, Object>>> recettes = new LinkedHashMap<>();
        List<Article> produits;
        Map<Long, Map<Long, BigDecimal>> stocks;
        if (existant != null) {
            if (!existant.getOuvrier().isActif()) {
                ouvriers.add(existant.getOuvrier());
            }
            produits = List.of(existant.getArticle());
            stocks = stockService.disponiblesParEntrepot(
                    existant.getLignes().stream().map(l -> l.getArticle().getId()).toList());
            recettes.put(existant.getArticle().getId(), existant.getLignes().stream()
                    .map(l -> matiere(l.getArticle(), l.getQuantiteParUnite())).toList());
        } else {
            List<Nomenclature> nomenclatures = nomenclatureService.lister().stream()
                    .filter(n -> n.getArticle().isActif()).toList();
            produits = nomenclatures.stream().map(Nomenclature::getArticle).toList();
            stocks = stockService.disponiblesParEntrepot(nomenclatures.stream()
                    .flatMap(n -> n.getLignes().stream()).map(l -> l.getArticle().getId()).distinct().toList());
            nomenclatures.forEach(n -> recettes.put(n.getArticle().getId(), n.getLignes().stream()
                    .map(l -> matiere(l.getArticle(), l.getQuantite())).toList()));
        }
        model.addAttribute("form", form);
        model.addAttribute("ordre", existant);
        model.addAttribute("ouvriers", ouvriers);
        model.addAttribute("produits", produits);
        model.addAttribute("recettes", recettes);
        model.addAttribute("stocks", stocks);
        model.addAttribute("entrepots", entrepotService.pourSaisie(existant == null ? null : existant.getEntrepot()));
        return "fabrication/of-saisie";
    }

    /** Matiere d'une recette pour of-saisie.js (besoins et alertes de stock calcules dans la page, selon l'entrepot). */
    private static Map<String, Object> matiere(Article article, BigDecimal parUnite) {
        return Map.of("articleId", article.getId(), "reference", article.getReference(),
                "designation", article.getDesignation(), "unite", article.getUnite().getLibelle(),
                "parUnite", parUnite);
    }

    private String afficherCloture(ClotureFabricationForm form, OrdreFabrication ordre, Model model) {
        List<MotifEcart> motifs = new ArrayList<>(referentielService.motifsEcart());
        ordre.getLignes().stream().map(LigneOrdreFabrication::getMotifEcart)
                .filter(m -> m != null && motifs.stream().noneMatch(x -> x.getId().equals(m.getId())))
                .forEach(motifs::add);
        model.addAttribute("form", form);
        model.addAttribute("ordre", ordre);
        model.addAttribute("motifs", motifs);
        model.addAttribute("entrepots", entrepotService.pourSaisie(ordre.getEntrepotProduit()));
        model.addAttribute("lignesOrdre", ordre.getLignes().stream()
                .collect(Collectors.toMap(LigneOrdreFabrication::getId, Function.identity())));
        return "fabrication/of-cloture";
    }
}
