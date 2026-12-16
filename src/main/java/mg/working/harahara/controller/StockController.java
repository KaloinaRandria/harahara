package mg.working.harahara.controller;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.service.ArticleService;
import mg.working.harahara.service.StockService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Consultation du stock (lecture seule) : vues stock/stock-liste et stock-mouvements.
 * Le stock ne bouge que par les documents valides (receptions, ventes, avoirs, fabrication, puis inventaires).
 */
@Controller
@RequestMapping("/stock")
@RequiredArgsConstructor
public class StockController {

    private static final int TAILLE_PAGE = 20;

    private final StockService stockService;
    private final ArticleService articleService;

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = "false") boolean rupture,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by("article.reference"));
        model.addAttribute("page", stockService.rechercher(q, rupture, pageable));
        model.addAttribute("valeurTotale", stockService.valeurTotale());
        model.addAttribute("q", q);
        model.addAttribute("rupture", rupture);
        return "stock/stock-liste";
    }

    @GetMapping("/articles/{id}")
    public String mouvements(@PathVariable Long id, @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("article", articleService.trouver(id));
        model.addAttribute("stock", stockService.trouverParArticle(id).orElse(null));
        model.addAttribute("page", stockService.mouvements(id, page));
        return "stock/stock-mouvements";
    }
}
