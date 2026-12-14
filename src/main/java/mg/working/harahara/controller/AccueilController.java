package mg.working.harahara.controller;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.service.UtilisateurService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequiredArgsConstructor
public class AccueilController {

    private final UtilisateurService utilisateurService;

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    /**
     * Accueil : pour l'instant l'utilisateur connecte et ses roles. Les indicateurs « a traiter »
     * et le tableau de bord des ventes (comme dans Tantana) s'ajouteront avec les modules.
     */
    @GetMapping("/")
    public String accueil(Authentication authentication, Model model) {
        utilisateurService.trouverParUsername(authentication.getName())
                .ifPresent(u -> model.addAttribute("utilisateur", u));
        return "index";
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
