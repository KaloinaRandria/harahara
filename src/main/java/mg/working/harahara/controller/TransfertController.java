package mg.working.harahara.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.Periode;
import mg.working.harahara.dto.TransfertForm;
import mg.working.harahara.entity.StockEntrepot;
import mg.working.harahara.entity.Transfert;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.EntrepotService;
import mg.working.harahara.service.StockService;
import mg.working.harahara.service.TransfertService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Transferts entre entrepots (TR) : vues stock/tr-liste, tr-saisie, tr-fiche. */
@Controller
@RequestMapping("/stock/transferts")
@RequiredArgsConstructor
public class TransfertController {

    private static final int TAILLE_PAGE = 20;
    /** Une ligne par article : au-dela de la limite de Spring (256). */
    private static final int LIGNES_MAX = 5000;
    private static final String GESTION = "hasAnyRole('ADMIN','GESTIONNAIRE_STOCK')";

    private final TransfertService transfertService;
    private final EntrepotService entrepotService;
    private final StockService stockService;

    @InitBinder
    public void limites(WebDataBinder binder) {
        binder.setAutoGrowCollectionLimit(LIGNES_MAX);
    }

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(required = false) Long entrepot,
                        @RequestParam(required = false) Periode periode,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by(Sort.Direction.DESC, "id"));
        FiltrePeriode filtre = FiltrePeriode.resoudre(periode, du, au, Periode.TOUT, FiltrePeriode.LISTE);
        model.addAttribute("page", transfertService.rechercher(q, entrepot, filtre, pageable));
        model.addAttribute("filtre", filtre);
        model.addAttribute("q", q);
        model.addAttribute("entrepot", entrepot);
        model.addAttribute("entrepots", entrepotService.listerActifs());
        return "stock/tr-liste";
    }

    @GetMapping("/{id}")
    public String fiche(@PathVariable Long id, Model model) {
        model.addAttribute("transfert", transfertService.trouverAvecDetails(id));
        return "stock/tr-fiche";
    }

    /** Changer l'entrepot de depart recharge la page avec son contenu. */
    @GetMapping("/nouveau")
    @PreAuthorize(GESTION)
    public String nouveau(@RequestParam(required = false) Long source, @RequestParam(required = false) Long destination,
                          Model model) {
        TransfertForm form = new TransfertForm();
        form.setSourceId(source == null ? entrepotService.principal().getId() : source);
        form.setDestinationId(destination);
        return afficherFormulaire(form, model);
    }

    @PostMapping("/enregistrer")
    @PreAuthorize(GESTION)
    public String enregistrer(@Valid @ModelAttribute("form") TransfertForm form, BindingResult erreurs,
                              Principal principal, Model model, RedirectAttributes redirect) {
        if (erreurs.hasErrors()) {
            return afficherFormulaire(form, model);
        }
        try {
            Transfert transfert = transfertService.enregistrer(form, principal.getName());
            redirect.addFlashAttribute("succes", "Transfert " + transfert.getNumero() + " enregistré : "
                    + transfert.getLignes().size() + " article(s) déplacé(s) vers « "
                    + transfert.getDestination().getNom() + " ».");
            return "redirect:/stock/transferts/" + transfert.getId();
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
        } catch (ObjectOptimisticLockingFailureException e) {
            erreurs.reject("concurrence", "Le stock a changé entre-temps. Vérifiez les quantités puis réessayez.");
        }
        return afficherFormulaire(form, model);
    }

    /** Une ligne par article en stock dans l'entrepot de depart ; les quantites deja saisies sont gardees. */
    private String afficherFormulaire(TransfertForm form, Model model) {
        List<StockEntrepot> stocks = form.getSourceId() == null ? List.of()
                : transfertService.transferables(form.getSourceId());
        // Les lignes ne sont reconstruites que si elles ne correspondent plus au stock : sinon les
        // erreurs de saisie resteraient attachees au mauvais article
        List<Long> attendus = stocks.stream().map(se -> se.getArticle().getId()).toList();
        if (!attendus.equals(form.getLignes().stream().map(TransfertForm.Ligne::getArticleId).toList())) {
            Map<Long, BigDecimal> saisies = new HashMap<>();
            form.getLignes().forEach(l -> saisies.put(l.getArticleId(), l.getQuantite()));
            List<TransfertForm.Ligne> lignes = new ArrayList<>();
            for (Long id : attendus) {
                TransfertForm.Ligne ligne = new TransfertForm.Ligne(id);
                ligne.setQuantite(saisies.get(id));
                lignes.add(ligne);
            }
            form.setLignes(lignes);
        }
        model.addAttribute("form", form);
        model.addAttribute("stocks", stocks);
        model.addAttribute("geles", form.getSourceId() == null ? Map.of() : stockService.articlesGeles(form.getSourceId()));
        model.addAttribute("entrepots", entrepotService.listerActifs());
        return "stock/tr-saisie";
    }
}
