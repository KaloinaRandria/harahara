package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.AvoirForm;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.entity.Avoir;
import mg.working.harahara.entity.LigneAvoir;
import mg.working.harahara.entity.LigneVente;
import mg.working.harahara.entity.StatutVente;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.entity.Vente;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.AvoirRepository;
import mg.working.harahara.repository.VenteRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Avoirs : seule facon de corriger une facture validee (retour client, erreur, geste commercial).
 * La quantite creditee s'exprime dans l'unite de la ligne de facture (pieces ou paquets) ;
 * le retour en stock, au choix, se fait en unites de stock au CMUP fige sur la facture.
 * Reserve aux roles ADMIN / CHECKER (voir le controleur) ; un CHECKER ne credite pas sa propre vente.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AvoirService {

    private final AvoirRepository avoirRepository;
    private final VenteRepository venteRepository;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final VenteService venteService;
    private final EntrepotService entrepotService;
    private final StockService stockService;
    private final NumerotationService numerotationService;

    public List<Avoir> lister(Long venteId) {
        return avoirRepository.findByVenteIdOrderByIdAsc(venteId);
    }

    public Page<Avoir> rechercher(String texte, FiltrePeriode periode, Pageable pageable) {
        return avoirRepository.rechercher(texte == null ? "" : texte.trim(),
                periode.debutRequete(), periode.finRequete(), pageable);
    }

    public List<Avoir> derniersDuClient(Long clientId) {
        return avoirRepository.findTop10ByVenteClientIdOrderByIdDesc(clientId);
    }

    public Avoir trouver(Long id) {
        return avoirRepository.findAvecDetails(id).orElseThrow(() -> new ElementIntrouvableException("Avoir", id));
    }

    /** Formulaire pre-rempli : une ligne par ligne de facture encore creditable, quantite 0, retour en stock coche. */
    public AvoirForm preparer(Vente vente) {
        AvoirForm form = new AvoirForm();
        form.setEntrepotId((vente.getEntrepot().isActif() ? vente.getEntrepot() : entrepotService.principal()).getId());
        vente.getLignes().stream()
                .filter(l -> l.getQuantiteCreditable().signum() > 0)
                .forEach(l -> form.getLignes().add(new AvoirForm.Ligne(l.getId())));
        return form;
    }

    /** Un CHECKER n'emet pas d'avoir sur sa propre vente ; l'ADMIN le peut. */
    public void verifierAuteur(Vente vente, String username) {
        Utilisateur utilisateur = utilisateurConnecte.trouver(username);
        if (utilisateur.getId().equals(vente.getVendeur().getId()) && !utilisateur.aLeRole("ADMIN")) {
            throw new RegleMetierException("Vous avez fait cette vente : l'avoir doit être émis par une autre personne.");
        }
    }

    @Transactional
    public Avoir creer(Long venteId, AvoirForm form, String username) {
        venteRepository.findPourMiseAJour(venteId)
                .orElseThrow(() -> new ElementIntrouvableException("Vente", venteId));
        Vente vente = venteService.trouverAvecDetails(venteId);
        if (vente.getStatut() != StatutVente.VALIDEE) {
            throw new RegleMetierException("Un avoir ne peut porter que sur une facture validée.");
        }
        verifierAuteur(vente, username);
        String motif = form.getMotif() == null ? null : form.getMotif().trim();
        if (motif == null || motif.isEmpty()) {
            throw new RegleMetierException("Le motif de l'avoir est obligatoire (il figure sur le document).");
        }
        Utilisateur utilisateur = utilisateurConnecte.trouver(username);

        Map<Long, LigneVente> lignesVente = vente.getLignes().stream()
                .collect(Collectors.toMap(LigneVente::getId, Function.identity()));

        Avoir avoir = new Avoir();
        avoir.setVente(vente);
        avoir.setEntrepot(form.getEntrepotId() == null ? vente.getEntrepot()
                : entrepotService.choisir(form.getEntrepotId(), vente.getEntrepot(), "entrepotId"));
        avoir.setMotif(motif.length() > 255 ? motif.substring(0, 255) : motif);
        avoir.setTauxTva(vente.getTauxTva());
        avoir.setSaisiPar(utilisateur);

        for (AvoirForm.Ligne saisie : form.getLignes()) {
            BigDecimal quantite = saisie.getQuantite() == null ? BigDecimal.ZERO : saisie.getQuantite();
            if (quantite.signum() == 0) {
                continue;
            }
            LigneVente lv = lignesVente.get(saisie.getLigneVenteId());
            if (lv == null) {
                throw new RegleMetierException("Ligne de facture inconnue.");
            }
            String unite = lv.getUniteVente().getLibelle().toLowerCase();
            if (quantite.signum() < 0 || quantite.compareTo(lv.getQuantiteCreditable()) > 0) {
                throw new RegleMetierException(lv.getArticle().getReference() + " (" + unite + ") : il reste au maximum "
                        + texte(lv.getQuantiteCreditable()) + " " + unite + "(s) à créditer.");
            }
            if (lv.isConditionnee() && quantite.stripTrailingZeros().scale() > 0) {
                throw new RegleMetierException(lv.getArticle().getReference() + " : vendu par " + unite
                        + ", il se crédite en nombre entier de " + unite + "s.");
            }
            LigneAvoir la = new LigneAvoir();
            la.setLigneVente(lv);
            la.setQuantite(quantite);
            la.setMontantHt(lv.getPrixUnitaireHt().multiply(quantite).setScale(2, RoundingMode.HALF_UP));
            la.setRetourStock(saisie.isRetourStock());
            avoir.ajouterLigne(la);
            lv.setQuantiteAvoir(lv.getQuantiteAvoir().add(quantite));
        }
        if (avoir.getLignes().isEmpty()) {
            throw new RegleMetierException("Indiquez au moins une quantité à créditer.");
        }

        avoir.calculerTotaux();
        // Dernier avoir qui solde toute la facture : ajuste a l'Ariary pres pour que le total
        // des avoirs egale exactement la facture (pas d'ecart d'arrondi residuel).
        boolean toutCredite = vente.getLignes().stream().allMatch(l -> l.getQuantiteCreditable().signum() == 0);
        if (toutCredite) {
            List<Avoir> precedents = avoirRepository.findByVenteIdOrderByIdAsc(venteId);
            BigDecimal htDejaCredite = precedents.stream().map(Avoir::getTotalHt).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal coutDejaCredite = precedents.stream().map(Avoir::getCoutTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
            avoir.setTotalHt(vente.getTotalHt().subtract(htDejaCredite));
            avoir.setTotalTtc(vente.getTotalTtc().subtract(vente.getMontantAvoirs()));
            avoir.setTotalTva(avoir.getTotalTtc().subtract(avoir.getTotalHt()));
            if (vente.getCoutTotal() != null) {
                avoir.setCoutTotal(vente.getCoutTotal().subtract(coutDejaCredite));
            }
        }

        avoir.setNumero(numerotationService.prochainNumero(NumerotationService.AVOIR, avoir.getDateAvoir()));
        avoirRepository.save(avoir);

        // Retours en stock : verrous pris dans l'ordre des articles (meme regle que la vente)
        List<LigneAvoir> retours = new ArrayList<>(avoir.getLignes().stream().filter(LigneAvoir::isRetourStock).toList());
        retours.sort(Comparator.comparing((LigneAvoir la) -> la.getLigneVente().getArticle().getId()));
        for (LigneAvoir la : retours) {
            LigneVente lv = la.getLigneVente();
            stockService.retourVente(lv.getArticle(), la.getQuantiteEnStock(), lv.getCoutUnitaire(), avoir, utilisateur);
        }
        vente.setMontantAvoirs(vente.getMontantAvoirs().add(avoir.getTotalTtc()));
        return avoir;
    }

    private static String texte(BigDecimal valeur) {
        return valeur.stripTrailingZeros().toPlainString();
    }
}
