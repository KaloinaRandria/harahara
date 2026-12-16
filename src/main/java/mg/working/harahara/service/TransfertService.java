package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.TransfertForm;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.LigneTransfert;
import mg.working.harahara.entity.StockEntrepot;
import mg.working.harahara.entity.Transfert;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.StockEntrepotRepository;
import mg.working.harahara.repository.TransfertRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Transferts entre entrepots : immediats et sans controle (ni la quantite totale ni la valeur du stock
 * ne changent), definitifs une fois enregistres. Une erreur se corrige par un transfert inverse.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TransfertService {

    private final TransfertRepository transfertRepository;
    private final StockEntrepotRepository stockEntrepotRepository;
    private final EntrepotService entrepotService;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final NumerotationService numerotationService;
    private final StockService stockService;

    public Page<Transfert> rechercher(String texte, Long entrepotId, FiltrePeriode periode, Pageable pageable) {
        return transfertRepository.rechercher(texte == null ? "" : texte.trim(), entrepotId,
                periode.debutRequete(), periode.finRequete(), pageable);
    }

    public Transfert trouverAvecDetails(Long id) {
        return transfertRepository.findAvecDetails(id).orElseThrow(() -> new ElementIntrouvableException("Transfert", id));
    }

    /** Ce qui peut partir de l'entrepot : articles en stock, inactifs compris (pour pouvoir le vider). */
    public List<StockEntrepot> transferables(Long entrepotId) {
        return stockEntrepotRepository.findByEntrepotId(entrepotId).stream()
                .filter(se -> se.getQuantite().signum() > 0)
                .sorted(Comparator.comparing(se -> se.getArticle().getReference()))
                .toList();
    }

    @Transactional
    public Transfert enregistrer(TransfertForm form, String username) {
        Transfert transfert = new Transfert();
        transfert.setSource(entrepotService.choisir(form.getSourceId(), null, "sourceId"));
        transfert.setDestination(entrepotService.choisir(form.getDestinationId(), null, "destinationId"));
        if (transfert.getSource().getId().equals(transfert.getDestination().getId())) {
            throw new RegleMetierException("destinationId", "Choisissez un entrepôt différent de celui de départ");
        }
        transfert.setDateTransfert(form.getDateTransfert());
        transfert.setObservations(texte(form.getObservations()));
        transfert.setSaisiPar(utilisateurConnecte.trouver(username));

        Map<Long, Article> articles = transferables(form.getSourceId()).stream()
                .map(StockEntrepot::getArticle).collect(Collectors.toMap(Article::getId, Function.identity()));
        for (TransfertForm.Ligne saisie : form.getLignes()) {
            BigDecimal quantite = saisie.getQuantite();
            if (quantite == null || quantite.signum() == 0) {
                continue;
            }
            Article article = articles.remove(saisie.getArticleId());
            if (article == null) {
                throw new RegleMetierException("Un article n'est plus en stock dans cet entrepôt, ou figure en double. Rechargez la page.");
            }
            LigneTransfert ligne = new LigneTransfert();
            ligne.setArticle(article);
            ligne.setQuantite(quantite);
            transfert.ajouterLigne(ligne);
        }
        if (transfert.getLignes().isEmpty()) {
            throw new RegleMetierException("Indiquez la quantité à déplacer pour au moins un article.");
        }

        transfert.setNumero(numerotationService.prochainNumero(NumerotationService.TRANSFERT, form.getDateTransfert()));
        transfertRepository.save(transfert);
        // Verrous pris dans l'ordre des articles, comme pour les ventes
        transfert.getLignes().stream().sorted(Comparator.comparing(l -> l.getArticle().getId()))
                .forEach(l -> stockService.transferer(l.getArticle(), l.getQuantite(), transfert));
        return transfert;
    }

    private static String texte(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
