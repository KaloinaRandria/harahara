package mg.working.harahara.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.Creance;
import mg.working.harahara.entity.Client;
import mg.working.harahara.entity.TypeClient;
import mg.working.harahara.exception.DoublonException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.AvoirService;
import mg.working.harahara.service.ClientService;
import mg.working.harahara.service.EncaissementService;
import mg.working.harahara.service.VenteService;
import org.springframework.data.domain.Page;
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

import java.math.BigDecimal;
import java.util.List;

/**
 * Fichier clients et creances (acces ADMIN et VENDEUR, voir SecurityConfig) : vues clients/client-liste,
 * client-saisie, client-fiche, creance-liste.
 */
@Controller
@RequestMapping("/clients")
@RequiredArgsConstructor
public class ClientController {

    private static final int TAILLE_PAGE = 20;

    private static final int IMPAYEES_FICHE = 20;

    private final ClientService clientService;
    private final VenteService venteService;
    private final AvoirService avoirService;
    private final EncaissementService encaissementService;

    @ModelAttribute("types")
    public TypeClient[] types() {
        return TypeClient.values();
    }

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = FiltreStatut.ACTIFS) String statut,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        // le client comptoir toujours en tete, puis ordre alphabetique
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE,
                Sort.by(Sort.Direction.DESC, "comptoir").and(Sort.by("nom")));
        Page<Client> clients = clientService.rechercher(q, FiltreStatut.versBooleen(statut), pageable);
        model.addAttribute("page", clients);
        model.addAttribute("encours", venteService.encoursClients(clients.getContent()));
        model.addAttribute("q", q);
        model.addAttribute("statut", statut);
        return "clients/client-liste";
    }

    /** Creances a ce jour : qui doit combien, et depuis quand. */
    @GetMapping("/creances")
    public String creances(Model model) {
        List<Creance> creances = venteService.creances();
        model.addAttribute("creances", creances);
        model.addAttribute("total", creances.stream().map(Creance::reste).reduce(BigDecimal.ZERO, BigDecimal::add));
        return "clients/creance-liste";
    }

    @GetMapping("/{id}")
    public String fiche(@PathVariable Long id, Model model) {
        Client client = clientService.trouver(id);
        BigDecimal encours = venteService.encoursClient(id);
        model.addAttribute("client", client);
        model.addAttribute("encours", encours);
        model.addAttribute("disponible", client.getPlafondCredit().subtract(encours).max(BigDecimal.ZERO));
        model.addAttribute("impayees", venteService.impayeesClient(id, PageRequest.of(0, IMPAYEES_FICHE)));
        model.addAttribute("encaissements", encaissementService.derniersDuClient(id));
        model.addAttribute("avoirs", avoirService.derniersDuClient(id));
        return "clients/client-fiche";
    }

    @GetMapping("/nouveau")
    public String nouveau(Model model) {
        model.addAttribute("client", new Client());
        return "clients/client-saisie";
    }

    @GetMapping("/{id}/modifier")
    public String modifier(@PathVariable Long id, Model model) {
        model.addAttribute("client", clientService.trouver(id));
        return "clients/client-saisie";
    }

    @PostMapping("/enregistrer")
    public String enregistrer(@Valid @ModelAttribute("client") Client client,
                              BindingResult erreurs,
                              Model model,
                              RedirectAttributes redirect) {
        // le formulaire ne transmet pas « comptoir » : on le relit pour l'affichage en cas d'erreur
        if (client.getId() != null) {
            client.setComptoir(clientService.trouver(client.getId()).isComptoir());
        }
        if (erreurs.hasErrors()) {
            return "clients/client-saisie";
        }
        try {
            Client enregistre = clientService.enregistrer(client);
            redirect.addFlashAttribute("succes", "Client « " + enregistre.getNom() + " » enregistré.");
            return "redirect:/clients";
        } catch (DoublonException e) {
            erreurs.rejectValue(e.getChamp(), "doublon", e.getMessage());
            return "clients/client-saisie";
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
            return "clients/client-saisie";
        }
    }

    @PostMapping("/{id}/statut")
    public String basculerStatut(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            Client client = clientService.basculerActif(id);
            redirect.addFlashAttribute("succes", "Client « " + client.getNom() + " »"
                    + (client.isActif() ? " réactivé." : " désactivé."));
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        }
        return "redirect:/clients?statut=tous";
    }
}
