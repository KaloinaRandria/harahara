package mg.working.harahara.controller;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.Periode;
import mg.working.harahara.dto.TotalPaiementFournisseur;
import mg.working.harahara.service.DetteFournisseurService;
import mg.working.harahara.service.FournisseurService;
import mg.working.harahara.service.ReferentielService;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.List;

/**
 * Journal des paiements fournisseur : toutes les commandes, totaux par mode, export Excel
 * (acces ADMIN / ACHETEUR via SecurityConfig). Consultation seule : la saisie et l'annulation
 * se font sur la fiche de la commande.
 */
@Controller
@RequestMapping("/achats/paiements")
@RequiredArgsConstructor
public class PaiementFournisseurController {

    private static final int TAILLE_PAGE = 20;
    private static final MediaType EXCEL =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final DetteFournisseurService detteService;
    private final FournisseurService fournisseurService;
    private final ReferentielService referentielService;

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(required = false) Short mode,
                        @RequestParam(required = false) Long fournisseurId,
                        @RequestParam(required = false) Periode periode,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        FiltrePeriode filtre = filtre(periode, du, au);
        List<TotalPaiementFournisseur> totaux = detteService.totaux(q, mode, fournisseurId, filtre);
        model.addAttribute("page", detteService.journal(q, mode, fournisseurId, filtre,
                PageRequest.of(Math.max(page, 0), TAILLE_PAGE)));
        model.addAttribute("totaux", totaux);
        model.addAttribute("total", TotalPaiementFournisseur.somme(totaux));
        model.addAttribute("filtre", filtre);
        model.addAttribute("q", q);
        model.addAttribute("mode", mode);
        model.addAttribute("fournisseurId", fournisseurId);
        model.addAttribute("modes", referentielService.tousModesPaiement());
        model.addAttribute("fournisseurs", fournisseurService.listerActifs());
        return "paiements/paiement-fournisseur-liste";
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> exporter(@RequestParam(defaultValue = "") String q,
                                           @RequestParam(required = false) Short mode,
                                           @RequestParam(required = false) Long fournisseurId,
                                           @RequestParam(required = false) Periode periode,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au) {
        byte[] contenu = detteService.exporter(q, mode, fournisseurId, filtre(periode, du, au));
        return ResponseEntity.ok()
                .contentType(EXCEL)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("Paiements-fournisseur-" + LocalDate.now() + ".xlsx").build().toString())
                .body(contenu);
    }

    /** Par defaut le mois en cours, comme le journal des encaissements. */
    private static FiltrePeriode filtre(Periode periode, LocalDate du, LocalDate au) {
        return FiltrePeriode.resoudre(periode, du, au, Periode.MOIS, FiltrePeriode.ANALYSE);
    }
}
