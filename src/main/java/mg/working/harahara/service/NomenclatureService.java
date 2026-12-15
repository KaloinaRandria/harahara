package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.LigneNomenclatureForm;
import mg.working.harahara.dto.NomenclatureForm;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.LigneNomenclature;
import mg.working.harahara.entity.Nomenclature;
import mg.working.harahara.entity.TypeArticle;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.NomenclatureRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nomenclatures (recettes) : une par produit fini, matieres pour UNE unite fabriquee.
 * Un ordre de fabrication recopie la recette a sa creation : la modifier ici ne change pas
 * les ordres existants.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NomenclatureService {

    private final NomenclatureRepository nomenclatureRepository;
    private final ArticleService articleService;
    private final StockService stockService;
    private final UtilisateurConnecteService utilisateurConnecte;

    // ===================== Lecture =====================

    public List<Nomenclature> lister() {
        return nomenclatureRepository.listerAvecDetails();
    }

    public Nomenclature trouverAvecDetails(Long id) {
        return nomenclatureRepository.findAvecDetails(id)
                .orElseThrow(() -> new ElementIntrouvableException("Nomenclature", id));
    }

    /** Recette du produit, obligatoire pour creer un ordre de fabrication. */
    public Nomenclature trouverParArticle(Long articleId) {
        return nomenclatureRepository.findParArticle(articleId)
                .orElseThrow(() -> new RegleMetierException("articleId", "Ce produit n'a pas encore de nomenclature"));
    }

    public Optional<Long> idParArticle(Long articleId) {
        return nomenclatureRepository.findIdParArticle(articleId);
    }

    /**
     * Cout des matieres d'une unite, au CMUP actuel, par identifiant de nomenclature. Null si une
     * matiere n'est jamais entree en stock : son cout est inconnu, un total partiel serait trompeur.
     */
    public Map<Long, BigDecimal> coutsEstimes(Collection<Nomenclature> nomenclatures) {
        Map<Long, BigDecimal> cmups = stockService.cmups(nomenclatures.stream()
                .flatMap(n -> n.getLignes().stream()).map(l -> l.getArticle().getId()).collect(Collectors.toSet()));
        Map<Long, BigDecimal> couts = new HashMap<>();
        for (Nomenclature n : nomenclatures) {
            BigDecimal total = BigDecimal.ZERO;
            for (LigneNomenclature l : n.getLignes()) {
                BigDecimal cmup = cmups.get(l.getArticle().getId());
                total = total == null || cmup == null ? null : total.add(cmup.multiply(l.getQuantite()));
            }
            couts.put(n.getId(), total);
        }
        return couts;
    }

    public NomenclatureForm versFormulaire(Nomenclature nomenclature) {
        NomenclatureForm form = new NomenclatureForm();
        form.setId(nomenclature.getId());
        form.setVersion(nomenclature.getVersion());
        form.setArticleId(nomenclature.getArticle().getId());
        form.setObservations(nomenclature.getObservations());
        for (LigneNomenclature ligne : nomenclature.getLignes()) {
            LigneNomenclatureForm l = new LigneNomenclatureForm();
            l.setArticleId(ligne.getArticle().getId());
            l.setQuantite(Nombres.sansZeros(ligne.getQuantite()));
            form.getLignes().add(l);
        }
        return form;
    }

    // ===================== Ecriture =====================

    @Transactional
    public Nomenclature enregistrer(NomenclatureForm form, String username) {
        Nomenclature nomenclature;
        if (form.getId() == null) {
            Article produit = articleService.trouver(form.getArticleId());
            if (produit.getType() != TypeArticle.PRODUIT_FINI || !produit.isActif()) {
                throw new RegleMetierException("articleId", "Seul un produit fini actif peut avoir une nomenclature");
            }
            if (idParArticle(produit.getId()).isPresent()) {
                throw new RegleMetierException("articleId", "Ce produit a déjà une nomenclature : modifiez-la");
            }
            nomenclature = new Nomenclature();
            nomenclature.setArticle(produit);
        } else {
            nomenclature = trouverAvecDetails(form.getId());
            if (form.getVersion() != null && !form.getVersion().equals(nomenclature.getVersion())) {
                throw new RegleMetierException("La nomenclature a été modifiée entre-temps. Rechargez la page.");
            }
        }
        appliquerLignes(form, nomenclature);
        nomenclature.setObservations(texte(form.getObservations()));
        nomenclature.setModifiePar(utilisateurConnecte.trouver(username));
        nomenclature.setDateModification(LocalDateTime.now());
        return nomenclatureRepository.save(nomenclature);
    }

    private void appliquerLignes(NomenclatureForm form, Nomenclature nomenclature) {
        if (form.getLignes().isEmpty()) {
            throw new RegleMetierException("lignes", "Ajoutez au moins une matière");
        }
        Map<Long, LigneNomenclature> existantes = nomenclature.getLignes().stream()
                .collect(Collectors.toMap(l -> l.getArticle().getId(), Function.identity()));
        Set<Long> dejaVus = new HashSet<>();
        for (int i = 0; i < form.getLignes().size(); i++) {
            LigneNomenclatureForm saisie = form.getLignes().get(i);
            String champ = "lignes[" + i + "].articleId";
            if (!dejaVus.add(saisie.getArticleId())) {
                throw new RegleMetierException(champ, "Cette matière figure déjà dans la recette");
            }
            LigneNomenclature ligne = existantes.remove(saisie.getArticleId());
            if (ligne == null) {
                Article matiere = articleService.trouver(saisie.getArticleId());
                if (!matiere.getType().isConsommable()) {
                    throw new RegleMetierException(champ, "Un produit fini ne peut pas servir de matière");
                }
                if (!matiere.isActif()) {
                    throw new RegleMetierException(champ, "Cet article est désactivé");
                }
                ligne = new LigneNomenclature();
                ligne.setArticle(matiere);
                nomenclature.ajouterLigne(ligne);
            }
            ligne.setQuantite(saisie.getQuantite());
        }
        nomenclature.getLignes().removeAll(existantes.values());
    }

    private static String texte(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
