package mg.working.harahara.controller;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Stock;
import mg.working.harahara.service.ArticleService;
import mg.working.harahara.service.EntrepotService;
import mg.working.harahara.service.StockService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * Consultation du stock (lecture seule), tous entrepots ou un seul : vues stock/stock-liste et stock-mouvements.
 * Le stock ne bouge que par les documents (receptions, ventes, avoirs, fabrication, transferts, inventaires).
 */
@Controller
@RequestMapping("/stock")
@RequiredArgsConstructor
public class StockController {

    private static final int TAILLE_PAGE = 20;

    private final StockService stockService;
    private final ArticleService articleService;
    private final EntrepotService entrepotService;

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(required = false) Long entrepot,
                        @RequestParam(defaultValue = "false") boolean rupture,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by("article.reference"));
        Page<Stock> stocks = stockService.rechercher(q, entrepot, rupture, pageable);
        model.addAttribute("page", stocks);
        List<Long> ids = stocks.getContent().stream().map(s -> s.getArticle().getId()).toList();
        model.addAttribute("repartition", stockService.repartition(ids));
        // quantites de l'entrepot filtre ; sans filtre, la liste affiche la quantite totale
        model.addAttribute("quantites", entrepot == null ? Map.of()
                : stockService.disponiblesParEntrepot(ids).getOrDefault(entrepot, Map.of()));
        model.addAttribute("valeurTotale", stockService.valeurTotale(entrepot));
        model.addAttribute("entrepot", entrepot);
        model.addAttribute("entrepots", entrepotService.listerActifs());
        model.addAttribute("q", q);
        model.addAttribute("rupture", rupture);
        return "stock/stock-liste";
    }

    @GetMapping("/articles/{id}")
    public String mouvements(@PathVariable Long id, @RequestParam(required = false) Long entrepot,
                             @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("article", articleService.trouver(id));
        model.addAttribute("stock", stockService.trouverParArticle(id).orElse(null));
        model.addAttribute("repartition", stockService.repartition(List.of(id)).getOrDefault(id, List.of()));
        model.addAttribute("entrepot", entrepot);
        model.addAttribute("page", stockService.mouvements(id, entrepot, page));
        return "stock/stock-mouvements";
    }
}
