package mg.working.harahara.controller;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.Periode;
import mg.working.harahara.dto.TotalEncaissement;
import mg.working.harahara.service.EncaissementService;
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
 * Journal des encaissements : paiements et remboursements de toutes les factures, totaux par mode,
 * export Excel (acces ADMIN / VENDEUR via SecurityConfig). Consultation seule : la saisie et
 * l'annulation se font sur la fiche de la facture.
 */
@Controller
@RequestMapping("/ventes/encaissements")
@RequiredArgsConstructor
public class EncaissementController {

    private static final int TAILLE_PAGE = 20;
    private static final MediaType EXCEL =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final EncaissementService encaissementService;
    private final ReferentielService referentielService;

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(required = false) Short mode,
                        @RequestParam(required = false) Periode periode,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        FiltrePeriode filtre = filtre(periode, du, au);
        List<TotalEncaissement> totaux = encaissementService.totaux(q, mode, filtre);
        model.addAttribute("page", encaissementService.rechercher(q, mode, filtre,
                PageRequest.of(Math.max(page, 0), TAILLE_PAGE)));
        model.addAttribute("totaux", totaux);
        model.addAttribute("total", TotalEncaissement.somme(totaux));
        model.addAttribute("filtre", filtre);
        model.addAttribute("q", q);
        model.addAttribute("mode", mode);
        model.addAttribute("modes", referentielService.tousModesPaiement());
        return "paiements/paiement-liste";
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> exporter(@RequestParam(defaultValue = "") String q,
                                           @RequestParam(required = false) Short mode,
                                           @RequestParam(required = false) Periode periode,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au) {
        byte[] contenu = encaissementService.exporter(q, mode, filtre(periode, du, au));
        return ResponseEntity.ok()
                .contentType(EXCEL)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("Encaissements-" + LocalDate.now() + ".xlsx").build().toString())
                .body(contenu);
    }

    /** Par defaut le mois en cours ; pas de « Toutes les dates » : les totaux portent toujours sur une periode. */
    private static FiltrePeriode filtre(Periode periode, LocalDate du, LocalDate au) {
        return FiltrePeriode.resoudre(periode, du, au, Periode.MOIS, FiltrePeriode.ANALYSE);
    }
}
