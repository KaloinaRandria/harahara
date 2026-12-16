package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.ArticleAInventorier;
import mg.working.harahara.dto.ComptageForm;
import mg.working.harahara.dto.InventaireForm;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.Entrepot;
import mg.working.harahara.entity.Inventaire;
import mg.working.harahara.entity.LigneInventaire;
import mg.working.harahara.entity.MotifEcart;
import mg.working.harahara.entity.StatutInventaire;
import mg.working.harahara.entity.Stock;
import mg.working.harahara.entity.StockEntrepot;
import mg.working.harahara.entity.TypeInventaire;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.ArticleRepository;
import mg.working.harahara.repository.InventaireRepository;
import mg.working.harahara.repository.StockEntrepotRepository;
import mg.working.harahara.repository.StockRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Inventaires physiques, un entrepot a la fois, selon la pratique standard :
 * <ol>
 *   <li>ouverture : photo du stock de l'entrepot et du CMUP, articles geles dans cet entrepot ;</li>
 *   <li>comptage a l'aveugle (le compteur ne voit pas le theorique), en une ou plusieurs fois ;</li>
 *   <li>fin du comptage : les ecarts apparaissent et doivent etre justifies ;</li>
 *   <li>validation par un CHECKER qui n'a ni cree ni compte : ajustements de stock au CMUP ;
 *       ou rejet avec motif : retour en comptage (recomptage).</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventaireService {

    /** Seuil de la classe A : articles qui portent 80 % de la valeur du stock. */
    private static final BigDecimal SEUIL_A = BigDecimal.valueOf(0.80);
    private static final BigDecimal SEUIL_B = BigDecimal.valueOf(0.95);

    private final InventaireRepository inventaireRepository;
    private final ArticleRepository articleRepository;
    private final StockRepository stockRepository;
    private final StockEntrepotRepository stockEntrepotRepository;
    private final EntrepotService entrepotService;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final NumerotationService numerotationService;
    private final StockService stockService;
    private final ReferentielService referentielService;

    // ===================== Lecture =====================

    /** @param statut null = tous ; @param entrepotId null = tous */
    public Page<Inventaire> rechercher(String texte, StatutInventaire statut, Long entrepotId, Pageable pageable) {
        return inventaireRepository.rechercher(texte == null ? "" : texte.trim(), statut, entrepotId, pageable);
    }

    public Inventaire trouverAvecDetails(Long id) {
        return inventaireRepository.findAvecDetails(id)
                .orElseThrow(() -> new ElementIntrouvableException("Inventaire", id));
    }

    public long nombreAValider() {
        return inventaireRepository.countByStatut(StatutInventaire.A_VALIDER);
    }

    /**
     * Articles qui peuvent etre comptes dans l'entrepot (actifs, ou inactifs s'il y en reste), tries par
     * valeur decroissante, avec leur classe ABC : la bonne pratique est de compter la classe A
     * souvent (chaque mois), la B chaque trimestre, la C une ou deux fois par an.
     */
    public List<ArticleAInventorier> articlesInventoriables(Long entrepotId) {
        Map<Long, BigDecimal> quantites = stockEntrepotRepository.findByEntrepotId(entrepotId).stream()
                .collect(Collectors.toMap(se -> se.getArticle().getId(), StockEntrepot::getQuantite));
        Map<Long, BigDecimal> cmups = stockService.cmups(quantites.keySet());
        Map<Long, String> geles = stockService.articlesGeles(entrepotId);

        record Candidat(Article article, BigDecimal quantite, BigDecimal valeur) {
        }
        List<Candidat> candidats = articleRepository.findAll().stream()
                .map(a -> {
                    BigDecimal q = quantites.getOrDefault(a.getId(), BigDecimal.ZERO);
                    return new Candidat(a, q, q.multiply(cmups.getOrDefault(a.getId(), BigDecimal.ZERO)));
                })
                .filter(c -> c.article().isActif() || c.quantite().signum() != 0)
                .sorted(Comparator.comparing(Candidat::valeur).reversed()
                        .thenComparing(c -> c.article().getReference()))
                .toList();

        BigDecimal total = candidats.stream().map(Candidat::valeur).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cumul = BigDecimal.ZERO;
        List<ArticleAInventorier> resultat = new ArrayList<>();
        for (Candidat c : candidats) {
            // la classe se decide sur le cumul AVANT l'article : le premier article est toujours A
            String classe = "C";
            if (total.signum() > 0 && c.valeur().signum() > 0) {
                BigDecimal part = cumul.divide(total, 4, RoundingMode.HALF_UP);
                classe = part.compareTo(SEUIL_A) < 0 ? "A" : part.compareTo(SEUIL_B) < 0 ? "B" : "C";
            }
            cumul = cumul.add(c.valeur());
            Article a = c.article();
            resultat.add(new ArticleAInventorier(a.getId(), a.getReference(), a.getDesignation(), a.getUnite().getLibelle(),
                    c.quantite(), c.valeur(), classe, a.isActif(), quantites.containsKey(a.getId()),
                    geles.get(a.getId())));
        }
        return resultat;
    }

    // ===================== Ouverture =====================

    @Transactional
    public Inventaire creer(InventaireForm form, String username) {
        Utilisateur createur = utilisateurConnecte.trouver(username);
        Entrepot entrepot = entrepotService.choisir(form.getEntrepotId(), null, "entrepotId");
        Map<Long, ArticleAInventorier> disponibles = articlesInventoriables(entrepot.getId()).stream()
                .collect(Collectors.toMap(ArticleAInventorier::id, Function.identity(), (x, y) -> x, LinkedHashMap::new));

        List<Long> ids;
        if (form.getType() == TypeInventaire.COMPLET) {
            ids = disponibles.values().stream().filter(ArticleAInventorier::dejaStocke)
                    .map(ArticleAInventorier::id).toList();
            List<String> geles = disponibles.values().stream().filter(ArticleAInventorier::isGele)
                    .map(ArticleAInventorier::inventaireGel).distinct().toList();
            if (!geles.isEmpty()) {
                throw new RegleMetierException("Un inventaire est déjà ouvert dans cet entrepôt (" + String.join(", ", geles)
                        + ") : validez-le ou annulez-le avant de lancer un inventaire complet.");
            }
        } else {
            ids = form.getArticleIds() == null ? List.of() : form.getArticleIds().stream().distinct().toList();
            if (ids.isEmpty()) {
                throw new RegleMetierException("articleIds", "Cochez au moins un article à compter.");
            }
            for (Long id : ids) {
                ArticleAInventorier a = disponibles.get(id);
                if (a == null) {
                    throw new RegleMetierException("articleIds", "Article inconnu, ou inactif et sans stock dans cet entrepôt.");
                }
                if (a.isGele()) {
                    throw new RegleMetierException("articleIds", a.reference() + " est déjà dans l'inventaire "
                            + a.inventaireGel() + " en cours.");
                }
            }
        }
        if (ids.isEmpty()) {
            throw new RegleMetierException("entrepotId", "Aucun article n'est encore passé par cet entrepôt. "
                    + "Choisissez un inventaire tournant pour compter des articles précis.");
        }

        Inventaire inventaire = new Inventaire();
        inventaire.setType(form.getType());
        inventaire.setEntrepot(entrepot);
        inventaire.setDateInventaire(form.getDateInventaire());
        inventaire.setObservations(texte(form.getObservations()));
        inventaire.setCreePar(createur);

        // Photo du stock : chaque article est verrouille le temps de la creation, une vente en cours de
        // validation passe avant ou apres, jamais au milieu. Verrous dans l'ordre des articles, comme partout ;
        // la repartition, deja chargee plus haut, est relue une fois les verrous pris.
        Map<Long, BigDecimal> cmups = new HashMap<>();
        ids.stream().sorted().forEach(id -> cmups.put(id,
                stockRepository.findPourMiseAJour(id).map(Stock::getCmup).orElse(BigDecimal.ZERO)));
        if (stockService.articlesGeles(entrepot.getId()).keySet().stream().anyMatch(ids::contains)) {
            throw new RegleMetierException("Un inventaire vient d'être ouvert sur certains de ces articles. Rechargez la page.");
        }
        Map<Long, BigDecimal> quantites = stockService.disponiblesParEntrepot(ids)
                .getOrDefault(entrepot.getId(), Map.of());
        articleRepository.findAllById(ids).stream()
                .sorted(Comparator.comparing(Article::getReference))
                .forEach(article -> {
                    LigneInventaire ligne = new LigneInventaire();
                    ligne.setArticle(article);
                    ligne.setQuantiteTheorique(quantites.getOrDefault(article.getId(), BigDecimal.ZERO));
                    ligne.setCmup(cmups.get(article.getId()));
                    inventaire.ajouterLigne(ligne);
                });

        inventaire.setNumero(numerotationService.prochainNumero(NumerotationService.INVENTAIRE, inventaire.getDateInventaire()));
        return inventaireRepository.save(inventaire);
    }

    // ===================== Comptage =====================

    /** Enregistre les quantites comptees ; si demande, termine le comptage (envoi en validation). */
    @Transactional
    public Inventaire enregistrerComptage(Long id, ComptageForm form, String username) {
        Inventaire inventaire = verrouiller(id);
        verifierVersion(inventaire, form.getVersion());
        if (!inventaire.isComptageModifiable()) {
            throw new RegleMetierException("Cet inventaire est " + inventaire.getStatut().getLibelle().toLowerCase()
                    + " : le comptage ne peut plus être modifié.");
        }
        Map<Long, LigneInventaire> lignes = lignesParId(inventaire);
        for (ComptageForm.Ligne saisie : form.getLignes()) {
            LigneInventaire ligne = lignes.get(saisie.getId());
            if (ligne == null) {
                throw new RegleMetierException("Ligne d'inventaire inconnue.");
            }
            ligne.setQuantiteComptee(saisie.getQuantiteComptee());
            ligne.setCommentaire(texte(saisie.getCommentaire()));
        }
        inventaire.setComptePar(utilisateurConnecte.trouver(username));

        if (form.isSoumettre()) {
            long restants = inventaire.getNombreLignes() - inventaire.getNombreComptees();
            if (restants > 0) {
                throw new RegleMetierException(restants + " article(s) pas encore compté(s). Saisissez 0 pour un article absent.");
            }
            inventaire.setStatut(StatutInventaire.A_VALIDER);
            inventaire.setDateSoumission(LocalDateTime.now());
        }
        return inventaire;
    }

    /** Justification des ecarts (motif + commentaire), apres la fin du comptage. */
    @Transactional
    public Inventaire justifier(Long id, ComptageForm form) {
        Inventaire inventaire = verrouiller(id);
        verifierVersion(inventaire, form.getVersion());
        if (inventaire.getStatut() != StatutInventaire.A_VALIDER) {
            throw new RegleMetierException("Les écarts se justifient une fois le comptage terminé, avant la validation.");
        }
        Map<Long, LigneInventaire> lignes = lignesParId(inventaire);
        for (ComptageForm.Ligne saisie : form.getLignes()) {
            LigneInventaire ligne = lignes.get(saisie.getId());
            if (ligne == null) {
                throw new RegleMetierException("Ligne d'inventaire inconnue.");
            }
            ligne.setMotifEcart(ligne.isAvecEcart() && saisie.getMotifEcartId() != null
                    ? referentielService.choisirMotifEcart(saisie.getMotifEcartId(), ligne.getMotifEcart(), null)
                    : null);
            ligne.setCommentaire(texte(saisie.getCommentaire()));
        }
        return inventaire;
    }

    // ===================== Controle (CHECKER) =====================

    /** @param version version affichee au controleur : refuse si les justifications ont change depuis */
    @Transactional
    public Inventaire valider(Long id, Long version, String username) {
        Inventaire inventaire = verrouiller(id);
        Utilisateur validateur = verifierControle(inventaire, username);
        verifierVersion(inventaire, version);
        long nonJustifies = inventaire.getNombreNonJustifies();
        if (nonJustifies > 0) {
            throw new RegleMetierException(nonJustifies + " écart(s) sans motif : chaque écart doit être justifié "
                    + "(motif, et commentaire si le motif l'exige) avant la validation.");
        }
        // Verrous pris dans l'ordre des articles, comme pour les ventes
        inventaire.getLignes().stream().filter(LigneInventaire::isAvecEcart)
                .sorted(Comparator.comparing(l -> l.getArticle().getId()))
                .forEach(l -> stockService.ajusterInventaire(l, validateur));
        inventaire.setStatut(StatutInventaire.VALIDE);
        inventaire.setValidePar(validateur);
        inventaire.setDateValidation(LocalDateTime.now());
        return inventaire;
    }

    /** Rejet : retour en comptage pour recompter (les quantites deja saisies sont conservees). */
    @Transactional
    public Inventaire rejeter(Long id, String motif, String username) {
        Inventaire inventaire = verrouiller(id);
        Utilisateur controleur = verifierControle(inventaire, username);
        if (motif == null || motif.isBlank()) {
            throw new RegleMetierException("Indiquez ce qu'il faut recompter et pourquoi.");
        }
        inventaire.setStatut(StatutInventaire.EN_COMPTAGE);
        inventaire.setMotifRejet(motif.trim());
        inventaire.setRejetePar(controleur);
        inventaire.setDateRejet(LocalDateTime.now());
        inventaire.setDateSoumission(null);
        return inventaire;
    }

    /** Annulation : aucun effet sur le stock, les articles sont degeles. */
    @Transactional
    public Inventaire annuler(Long id, String motif, String username) {
        Inventaire inventaire = verrouiller(id);
        if (!inventaire.getStatut().estOuvert()) {
            throw new RegleMetierException("Seul un inventaire en cours peut être annulé.");
        }
        if (motif == null || motif.isBlank()) {
            throw new RegleMetierException("Indiquez le motif de l'annulation.");
        }
        inventaire.setStatut(StatutInventaire.ANNULE);
        inventaire.setMotifAnnulation(motif.trim());
        inventaire.setAnnulePar(utilisateurConnecte.trouver(username));
        inventaire.setDateAnnulation(LocalDateTime.now());
        return inventaire;
    }

    // ===================== Regles =====================

    /** Principe des 4 yeux : le controleur n'a ni ouvert ni compte l'inventaire. */
    private Utilisateur verifierControle(Inventaire inventaire, String username) {
        if (inventaire.getStatut() != StatutInventaire.A_VALIDER) {
            throw new RegleMetierException("Cet inventaire est " + inventaire.getStatut().getLibelle().toLowerCase()
                    + " : il ne peut pas être contrôlé.");
        }
        return utilisateurConnecte.controleur(username,
                "Vous avez ouvert ou compté cet inventaire : il doit être contrôlé par une autre personne.",
                inventaire.getCreePar(), inventaire.getComptePar());
    }

    /** Verrouille l'inventaire AVANT d'en charger le detail : le statut lu est a jour. */
    private Inventaire verrouiller(Long id) {
        inventaireRepository.findPourMiseAJour(id);
        return trouverAvecDetails(id);
    }

    private static void verifierVersion(Inventaire inventaire, Long version) {
        if (version == null || !version.equals(inventaire.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(Inventaire.class, inventaire.getId());
        }
    }

    private static Map<Long, LigneInventaire> lignesParId(Inventaire inventaire) {
        return inventaire.getLignes().stream().collect(Collectors.toMap(LigneInventaire::getId, Function.identity()));
    }

    /** Motifs proposes a la justification. */
    public List<MotifEcart> motifs() {
        return referentielService.motifsEcart();
    }

    private static String texte(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
