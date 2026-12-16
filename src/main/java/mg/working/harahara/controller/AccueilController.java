package mg.working.harahara.controller;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.Periode;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.AccueilService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Controller
@RequiredArgsConstructor
public class AccueilController {

    private final AccueilService accueilService;

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    /**
     * Accueil : « a traiter » selon le role. Les montants (ventes, marges, creances) sont reserves a
     * l'ADMIN et au CHECKER ; le GESTIONNAIRE_STOCK suit la fabrication en quantites seulement.
     */
    @GetMapping("/")
    public String accueil(@RequestParam(required = false) Periode periode,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                          Authentication authentication, Model model) {
        boolean financier = aUnRole(authentication, "ADMIN", "CHECKER");
        boolean atelier = financier || aUnRole(authentication, "GESTIONNAIRE_STOCK");

        FiltrePeriode filtre = periodeAnalysee(periode, du, au);
        try {
            model.addAttribute("tableau", accueilService.tableau(financier, atelier, filtre));
        } catch (RegleMetierException e) {
            model.addAttribute("erreur", e.getMessage());
            filtre = periodeAnalysee(Periode.MOIS, null, null);
            model.addAttribute("tableau", accueilService.tableau(financier, atelier, filtre));
        }
        model.addAttribute("filtre", filtre);

        // liens des tuiles : memes droits que SecurityConfig (un CHECKER seul n'ouvre pas les ventes)
        model.addAttribute("ouvreAchats", aUnRole(authentication, "ADMIN", "ACHETEUR"));
        model.addAttribute("ouvreVentes", aUnRole(authentication, "ADMIN", "VENDEUR"));
        model.addAttribute("ouvreFabrication", aUnRole(authentication, "ADMIN", "GESTIONNAIRE_STOCK"));
        model.addAttribute("ouvreStock", aUnRole(authentication, "ADMIN", "ACHETEUR", "GESTIONNAIRE_STOCK"));
        model.addAttribute("ouvreInventaires", aUnRole(authentication, "ADMIN", "ACHETEUR", "GESTIONNAIRE_STOCK", "CHECKER"));
        return "index";
    }

    /** Mois en cours par defaut ; une date manquante est completee par celle du mois en cours. */
    private static FiltrePeriode periodeAnalysee(Periode periode, LocalDate du, LocalDate au) {
        FiltrePeriode filtre = FiltrePeriode.resoudre(periode == Periode.TOUT ? null : periode, du, au,
                Periode.MOIS, FiltrePeriode.ANALYSE);
        if (filtre.du() != null && filtre.au() != null) {
            return filtre;
        }
        LocalDate[] mois = Periode.MOIS.bornes(LocalDate.now());
        return FiltrePeriode.resoudre(null, filtre.du() == null ? mois[0] : filtre.du(),
                filtre.au() == null ? mois[1] : filtre.au(), Periode.MOIS, FiltrePeriode.ANALYSE);
    }

    private static boolean aUnRole(Authentication authentication, String... roles) {
        Set<String> cherches = Arrays.stream(roles).map(r -> "ROLE_" + r).collect(Collectors.toSet());
        return authentication.getAuthorities().stream().anyMatch(a -> cherches.contains(a.getAuthority()));
    }

    /**
     * Toutes methodes : Spring Security fait un « forward » vers cette page en conservant
     * la methode de la requete refusee (un POST refuse arrive donc ici en POST).
     */
    @RequestMapping("/acces-refuse")
    public String accesRefuse() {
        return "acces-refuse";
    }
}
