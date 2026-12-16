package mg.working.harahara.controller;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.AvoirForm;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.LigneVenteForm;
import mg.working.harahara.dto.Periode;
import mg.working.harahara.dto.VenteForm;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.Avoir;
import mg.working.harahara.entity.Client;
import mg.working.harahara.entity.Paiement;
import mg.working.harahara.entity.Remboursement;
import mg.working.harahara.entity.StatutVente;
import mg.working.harahara.entity.Vente;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.service.AvoirService;
import mg.working.harahara.service.ClientService;
import mg.working.harahara.service.EntrepotService;
import mg.working.harahara.service.FactureService;
import mg.working.harahara.service.Montants;
import mg.working.harahara.service.PaiementService;
import mg.working.harahara.service.ParametreService;
import mg.working.harahara.service.ReferentielService;
import mg.working.harahara.service.RemboursementService;
import mg.working.harahara.service.StockService;
import mg.working.harahara.service.VenteService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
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
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Factures de vente (FV) : vues ventes/fv-liste, fv-saisie, fv-fiche (acces ADMIN / VENDEUR
 * via SecurityConfig). Le controle des ventes hors regles et les avoirs (av-saisie, av-fiche)
 * sont reserves aux CHECKER / ADMIN ; la regle « pas sa propre vente » est verifiee dans le
 * service. Les paiements s'enregistrent sur la fiche ; seule l'ADMIN annule un paiement.
 * Le trop-percu laisse par un avoir est rembourse par un CHECKER / ADMIN, annulation par l'ADMIN.
 */
@Controller
@RequestMapping("/ventes")
@RequiredArgsConstructor
public class VenteController {

    private static final int TAILLE_PAGE = 20;
    private static final String CONTROLE = "hasAnyRole('ADMIN','CHECKER')";

    private final VenteService venteService;
    private final ClientService clientService;
    private final StockService stockService;
    private final EntrepotService entrepotService;
    private final ParametreService parametreService;
    private final FactureService factureService;
    private final PaiementService paiementService;
    private final RemboursementService remboursementService;
    private final AvoirService avoirService;
    private final ReferentielService referentielService;
    private final SmartValidator validator;

    // ===================== Liste et fiche =====================

    @GetMapping
    public String liste(@RequestParam(defaultValue = "") String q,
                        @RequestParam(required = false) StatutVente statut,
                        @RequestParam(defaultValue = "false") boolean impayees,
                        @RequestParam(required = false) Periode periode,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        var pageable = PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by(Sort.Direction.DESC, "id"));
        // par defaut : toutes les dates (filtre sur la date de vente)
        FiltrePeriode filtre = FiltrePeriode.resoudre(periode, du, au, Periode.TOUT, FiltrePeriode.LISTE);
        model.addAttribute("page", impayees
                ? venteService.rechercherImpayees(q, filtre, pageable)
                : venteService.rechercher(q, statut, filtre, pageable));
        model.addAttribute("filtre", filtre);
        model.addAttribute("q", q);
        model.addAttribute("statut", impayees ? null : statut);
        model.addAttribute("impayees", impayees);
        model.addAttribute("statuts", StatutVente.values());
        return "ventes/fv-liste";
    }

    @GetMapping("/{id}")
    public String fiche(@PathVariable Long id, Model model) {
        Vente vente = venteService.trouverAvecDetails(id);
        model.addAttribute("vente", vente);
        // brouillon : prevenir le vendeur si la validation demandera un controle
        model.addAttribute("motifsControle",
                vente.getStatut() == StatutVente.BROUILLON ? venteService.motifsDeControle(vente) : List.of());
        if (vente.getStatut() == StatutVente.VALIDEE) {
            model.addAttribute("paiements", paiementService.lister(id));
            model.addAttribute("remboursements", remboursementService.lister(id));
            List<Avoir> avoirs = avoirService.lister(id);
            model.addAttribute("avoirs", avoirs);
            model.addAttribute("margeAvoirs", avoirs.stream().map(Avoir::getMarge).reduce(BigDecimal.ZERO, BigDecimal::add));
            model.addAttribute("modes", referentielService.modesPaiement());
            model.addAttribute("aujourdhui", LocalDate.now());
        }
        return "ventes/fv-fiche";
    }

    // ===================== Paiements =====================

    @PostMapping("/{id}/paiements")
    public String encaisser(@PathVariable Long id,
                            @RequestParam(required = false) BigDecimal montant,
                            @RequestParam(required = false) Short mode,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                            @RequestParam(defaultValue = "") String reference,
                            Principal principal, RedirectAttributes redirect) {
        try {
            Paiement p = paiementService.enregistrer(id, date, montant, mode, reference, principal.getName());
            redirect.addFlashAttribute("succes", "Paiement de " + Montants.ariary(p.getMontant()) + " ("
                    + p.getMode().getLibelle() + ") enregistré.");
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La facture a été modifiée entre-temps. Réessayez.");
        }
        return "redirect:/ventes/" + id;
    }

    @PostMapping("/paiements/{paiementId}/annuler")
    @PreAuthorize("hasRole('ADMIN')")
    public String annulerPaiement(@PathVariable Long paiementId, @RequestParam(defaultValue = "") String motif,
                                  Principal principal, RedirectAttributes redirect) {
        Long venteId = paiementService.venteDe(paiementId);
        try {
            paiementService.annuler(paiementId, motif, principal.getName());
            redirect.addFlashAttribute("succes", "Paiement annulé : le reste à payer a été recalculé.");
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La facture a été modifiée entre-temps. Réessayez.");
        }
        return "redirect:/ventes/" + venteId;
    }

    // ===================== Remboursements du trop-percu =====================

    @PostMapping("/{id}/remboursements")
    @PreAuthorize(CONTROLE)
    public String rembourser(@PathVariable Long id,
                             @RequestParam(required = false) BigDecimal montant,
                             @RequestParam(required = false) Short mode,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                             @RequestParam(defaultValue = "") String reference,
                             Principal principal, RedirectAttributes redirect) {
        try {
            Remboursement r = remboursementService.enregistrer(id, date, montant, mode, reference, principal.getName());
            redirect.addFlashAttribute("succes", "Remboursement de " + Montants.ariary(r.getMontant()) + " ("
                    + r.getMode().getLibelle() + ") enregistré.");
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La facture a été modifiée entre-temps. Réessayez.");
        }
        return "redirect:/ventes/" + id;
    }

    @PostMapping("/remboursements/{remboursementId}/annuler")
    @PreAuthorize("hasRole('ADMIN')")
    public String annulerRemboursement(@PathVariable Long remboursementId, @RequestParam(defaultValue = "") String motif,
                                       Principal principal, RedirectAttributes redirect) {
        Long venteId = remboursementService.venteDe(remboursementId);
        try {
            remboursementService.annuler(remboursementId, motif, principal.getName());
            redirect.addFlashAttribute("succes", "Remboursement annulé : le solde de la facture a été recalculé.");
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La facture a été modifiée entre-temps. Réessayez.");
        }
        return "redirect:/ventes/" + venteId;
    }

    // ===================== Avoirs =====================

    @GetMapping("/avoirs")
    public String listeAvoirs(@RequestParam(defaultValue = "") String q,
                              @RequestParam(required = false) Periode periode,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                              @RequestParam(defaultValue = "0") int page,
                              Model model) {
        FiltrePeriode filtre = FiltrePeriode.resoudre(periode, du, au, Periode.TOUT, FiltrePeriode.LISTE);
        model.addAttribute("page", avoirService.rechercher(q, filtre,
                PageRequest.of(Math.max(page, 0), TAILLE_PAGE, Sort.by(Sort.Direction.DESC, "id"))));
        model.addAttribute("filtre", filtre);
        model.addAttribute("q", q);
        return "ventes/av-liste";
    }

    @GetMapping("/{id}/avoirs/nouveau")
    @PreAuthorize(CONTROLE)
    public String nouvelAvoir(@PathVariable Long id, Principal principal, Model model, RedirectAttributes redirect) {
        Vente vente = venteService.trouverAvecDetails(id);
        if (!vente.isCreditable()) {
            redirect.addFlashAttribute("erreur", vente.getStatut() == StatutVente.VALIDEE
                    ? "Toute la facture a déjà été créditée." : "Un avoir ne peut porter que sur une facture validée.");
            return "redirect:/ventes/" + id;
        }
        try {
            avoirService.verifierAuteur(vente, principal.getName());
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
            return "redirect:/ventes/" + id;
        }
        return afficherAvoir(vente, avoirService.preparer(vente), null, model);
    }

    @PostMapping("/{id}/avoirs")
    @PreAuthorize(CONTROLE)
    public String creerAvoir(@PathVariable Long id, @ModelAttribute("form") AvoirForm form,
                             Principal principal, Model model, RedirectAttributes redirect) {
        try {
            Avoir avoir = avoirService.creer(id, form, principal.getName());
            redirect.addFlashAttribute("succes", "Avoir " + avoir.getNumero() + " émis pour "
                    + Montants.ariary(avoir.getTotalTtc()) + (avoir.getTauxTva().signum() > 0 ? " TTC." : "."));
            return "redirect:/ventes/avoirs/" + avoir.getId();
        } catch (RegleMetierException e) {
            return afficherAvoir(venteService.trouverAvecDetails(id), form, e.getMessage(), model);
        } catch (ObjectOptimisticLockingFailureException e) {
            return afficherAvoir(venteService.trouverAvecDetails(id), form,
                    "La facture ou le stock a été modifié entre-temps. Vérifiez les quantités puis réessayez.", model);
        }
    }

    @GetMapping("/avoirs/{avoirId}")
    public String ficheAvoir(@PathVariable Long avoirId, Model model) {
        model.addAttribute("avoir", avoirService.trouver(avoirId));
        return "ventes/av-fiche";
    }

    private String afficherAvoir(Vente vente, AvoirForm form, String erreur, Model model) {
        model.addAttribute("vente", vente);
        model.addAttribute("form", form);
        model.addAttribute("lignesVente", vente.getLignes().stream()
                .collect(Collectors.toMap(l -> l.getId(), Function.identity())));
        model.addAttribute("erreur", erreur);
        model.addAttribute("entrepots", entrepotService.pourSaisie(vente.getEntrepot()));
        return "ventes/av-saisie";
    }

    @GetMapping("/{id}/facture.pdf")
    public ResponseEntity<byte[]> facture(@PathVariable Long id) {
        Vente vente = venteService.trouverAvecDetails(id);
        byte[] contenu = factureService.genererPdf(id);
        return pdf(contenu, "Facture-" + vente.getNumero());
    }

    @GetMapping("/avoirs/{avoirId}/avoir.pdf")
    public ResponseEntity<byte[]> avoirPdf(@PathVariable Long avoirId) {
        return pdf(factureService.genererAvoir(avoirId), "Avoir-" + avoirService.trouver(avoirId).getNumero());
    }

    /** Le PDF, ou le retour a la facture avec un message si le paiement a ete annule. */
    @GetMapping("/paiements/{paiementId}/recu.pdf")
    public Object recu(@PathVariable Long paiementId, RedirectAttributes redirect) {
        Long venteId = paiementService.venteDe(paiementId);
        try {
            return pdf(factureService.genererRecu(paiementId),
                    "Recu-" + venteService.trouverAvecDetails(venteId).getNumero() + "-" + paiementId);
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
            return "redirect:/ventes/" + venteId;
        }
    }

    private static ResponseEntity<byte[]> pdf(byte[] contenu, String nom) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(nom + ".pdf").build().toString())
                .body(contenu);
    }

    // ===================== Saisie =====================

    @GetMapping("/nouvelle")
    public String nouvelle(Model model) {
        VenteForm form = new VenteForm();
        form.setClientId(clientService.comptoir().getId());
        form.setEntrepotId(entrepotService.principal().getId());
        form.getLignes().add(new LigneVenteForm());
        return afficherFormulaire(form, null, model);
    }

    @GetMapping("/{id}/modifier")
    public String modifier(@PathVariable Long id, Model model, RedirectAttributes redirect) {
        Vente vente = venteService.trouverAvecDetails(id);
        if (!vente.isModifiable()) {
            redirect.addFlashAttribute("erreur", "Seul un brouillon peut être modifié.");
            return "redirect:/ventes/" + id;
        }
        return afficherFormulaire(venteService.versFormulaire(vente), vente, model);
    }

    @PostMapping("/enregistrer")
    public String enregistrer(@ModelAttribute("form") VenteForm form,
                              BindingResult erreurs,
                              Principal principal,
                              Model model,
                              RedirectAttributes redirect) {
        // Les lignes vides ne sont pas des erreurs : on les ignore avant de valider
        form.retirerLignesVides();
        validator.validate(form, erreurs);
        Vente existante = form.getId() == null ? null : venteService.trouverAvecDetails(form.getId());
        if (erreurs.hasErrors()) {
            return afficherFormulaire(form, existante, model);
        }
        try {
            Vente vente = venteService.enregistrer(form, principal.getName());
            redirect.addFlashAttribute("succes", vente.getLibelle()
                    + " enregistré. Vérifiez puis cliquez sur « Valider la vente » pour émettre la facture.");
            return "redirect:/ventes/" + vente.getId();
        } catch (RegleMetierException e) {
            if (e.getChamp() != null) {
                erreurs.rejectValue(e.getChamp(), "regle", e.getMessage());
            } else {
                erreurs.reject("regle", e.getMessage());
            }
            return afficherFormulaire(form, existante, model);
        } catch (ObjectOptimisticLockingFailureException e) {
            erreurs.reject("concurrence", "La vente a été modifiée entre-temps. Rechargez la page.");
            return afficherFormulaire(form, existante, model);
        }
    }

    @PostMapping("/{id}/supprimer")
    public String supprimer(@PathVariable Long id, Principal principal, RedirectAttributes redirect) {
        try {
            venteService.supprimer(id, principal.getName());
            redirect.addFlashAttribute("succes", "Brouillon supprimé.");
            return "redirect:/ventes";
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
            return "redirect:/ventes/" + id;
        }
    }

    // ===================== Validation et controle =====================

    @PostMapping("/{id}/valider")
    public String valider(@PathVariable Long id, Principal principal, RedirectAttributes redirect) {
        return agir(id, redirect, () -> venteService.soumettre(id, principal.getName()));
    }

    @PostMapping("/{id}/approuver")
    @PreAuthorize(CONTROLE)
    public String approuver(@PathVariable Long id, @RequestParam(defaultValue = "") String commentaire,
                            Principal principal, RedirectAttributes redirect) {
        return agir(id, redirect, () -> venteService.approuver(id, commentaire, principal.getName()));
    }

    @PostMapping("/{id}/refuser")
    @PreAuthorize(CONTROLE)
    public String refuser(@PathVariable Long id, @RequestParam(defaultValue = "") String commentaire,
                          Principal principal, RedirectAttributes redirect) {
        return agir(id, redirect, () -> venteService.refuser(id, commentaire, principal.getName()));
    }

    private String agir(Long id, RedirectAttributes redirect, Supplier<Vente> action) {
        try {
            Vente vente = action.get();
            redirect.addFlashAttribute("succes", switch (vente.getStatut()) {
                case VALIDEE -> "Facture " + vente.getNumero() + " émise : le stock a été mis à jour.";
                case A_VALIDER -> "La vente dépasse les règles (remise, prix ou plafond de crédit) : elle est envoyée en contrôle à un CHECKER.";
                case BROUILLON -> "Vente refusée et renvoyée au vendeur pour correction.";
            });
        } catch (RegleMetierException e) {
            redirect.addFlashAttribute("erreur", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            redirect.addFlashAttribute("erreur", "La vente ou le stock a été modifié entre-temps. Réessayez.");
        }
        return "redirect:/ventes/" + id;
    }

    // ===================== Donnees du formulaire =====================

    /** Clients actifs (+ celui de la vente s'il a ete desactive), articles vendables et leur stock. */
    private String afficherFormulaire(VenteForm form, Vente existante, Model model) {
        List<Client> clients = new ArrayList<>(clientService.listerActifs());
        if (existante != null && !existante.getClient().isActif()) {
            clients.add(existante.getClient());
        }
        List<Article> articles = venteService.articlesVendables();

        model.addAttribute("form", form);
        model.addAttribute("vente", existante);
        model.addAttribute("clients", clients);
        model.addAttribute("articles", articles);
        model.addAttribute("entrepots", entrepotService.pourSaisie(existante == null ? null : existante.getEntrepot()));
        // stock par entrepot : fv-saisie.js met a jour les quantites disponibles quand l'entrepot change
        model.addAttribute("stocks", stockService.disponiblesParEntrepot(articles.stream().map(Article::getId).toList()));
        model.addAttribute("parametre", parametreService.obtenir());
        return "ventes/fv-saisie";
    }
}
