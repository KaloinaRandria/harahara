package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.ClotureFabricationForm;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.LigneClotureForm;
import mg.working.harahara.dto.LigneRemiseForm;
import mg.working.harahara.dto.OrdreFabricationForm;
import mg.working.harahara.entity.LigneNomenclature;
import mg.working.harahara.entity.LigneOrdreFabrication;
import mg.working.harahara.entity.MotifEcart;
import mg.working.harahara.entity.MouvementStock;
import mg.working.harahara.entity.Nomenclature;
import mg.working.harahara.entity.OrdreFabrication;
import mg.working.harahara.entity.Ouvrier;
import mg.working.harahara.entity.StatutFabrication;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.OrdreFabricationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Ordres de fabrication (OF), avec double controle a chaque etape : un MAKER saisit, un CHECKER
 * (autre personne) valide ou refuse. Le stock bouge a la validation de la remise (sortie des
 * matieres) puis de la cloture (retour des matieres, entree des produits finis au cout de revient).
 * Toute ecriture verrouille d'abord l'ordre ; les stocks sont verrouilles dans l'ordre des articles.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrdreFabricationService {

    private static final Set<StatutFabrication> A_VALIDER = EnumSet.copyOf(
            Arrays.stream(StatutFabrication.values()).filter(StatutFabrication::isAValider).toList());

    private final OrdreFabricationRepository ordreRepository;
    private final NomenclatureService nomenclatureService;
    private final OuvrierService ouvrierService;
    private final ReferentielService referentielService;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final NumerotationService numerotationService;
    private final EntrepotService entrepotService;
    private final StockService stockService;

    // ===================== Lecture =====================

    /**
     * @param statut   null = tous
     * @param aValider true = seulement les ordres en attente d'un controleur (remise ou cloture)
     */
    public Page<OrdreFabrication> rechercher(String texte, StatutFabrication statut, boolean aValider,
                                             FiltrePeriode periode, Pageable pageable) {
        Collection<StatutFabrication> statuts = aValider ? A_VALIDER
                : statut != null ? List.of(statut) : List.of(StatutFabrication.values());
        return ordreRepository.rechercher(texte == null ? "" : texte.trim(), statuts,
                periode.debutRequete(), periode.finRequete(), pageable);
    }

    public OrdreFabrication trouverAvecDetails(Long id) {
        return ordreRepository.findAvecDetails(id)
                .orElseThrow(() -> new ElementIntrouvableException("Ordre de fabrication", id));
    }

    public long nombreAValider() {
        return ordreRepository.countByStatutIn(A_VALIDER);
    }

    // ===================== Formulaires =====================

    public OrdreFabricationForm versFormulaire(OrdreFabrication ordre) {
        OrdreFabricationForm form = new OrdreFabricationForm();
        form.setId(ordre.getId());
        form.setVersion(ordre.getVersion());
        form.setArticleId(ordre.getArticle().getId());
        form.setOuvrierId(ordre.getOuvrier().getId());
        form.setEntrepotId(ordre.getEntrepot().getId());
        form.setDateOrdre(ordre.getDateOrdre());
        form.setQuantitePrevue(Nombres.sansZeros(ordre.getQuantitePrevue()));
        form.setObservations(ordre.getObservations());
        for (LigneOrdreFabrication ligne : ordre.getLignes()) {
            LigneRemiseForm l = new LigneRemiseForm();
            l.setArticleId(ligne.getArticle().getId());
            l.setQuantiteRemise(Nombres.sansZeros(ligne.getQuantiteRemise()));
            form.getLignes().add(l);
        }
        return form;
    }

    /** Premiere saisie : quantite prevue proposee en pieces bonnes ; ensuite, la saisie precedente. */
    public ClotureFabricationForm versFormulaireCloture(OrdreFabrication ordre) {
        ClotureFabricationForm form = new ClotureFabricationForm();
        form.setVersion(ordre.getVersion());
        form.setQuantiteBonne(Nombres.sansZeros(
                ordre.getQuantiteBonne() == null ? ordre.getQuantitePrevue() : ordre.getQuantiteBonne()));
        form.setQuantiteRatee(ordre.getQuantiteRatee() == null ? BigDecimal.ZERO
                : Nombres.sansZeros(ordre.getQuantiteRatee()));
        form.setEntrepotProduitId((ordre.getEntrepotProduit() == null ? entrepotService.principal()
                : ordre.getEntrepotProduit()).getId());
        form.setMainOeuvre(Nombres.sansZeros(ordre.getMainOeuvre()));
        form.setObservations(ordre.getObservationsCloture());
        for (LigneOrdreFabrication ligne : ordre.getLignes()) {
            LigneClotureForm l = new LigneClotureForm();
            l.setLigneId(ligne.getId());
            l.setQuantiteRendue(Nombres.sansZeros(ligne.getQuantiteRendue()));
            l.setMotifId(ligne.getMotifEcart() == null ? null : ligne.getMotifEcart().getId());
            l.setCommentaire(ligne.getCommentaire());
            form.getLignes().add(l);
        }
        return form;
    }

    // ===================== Ordre et remise des matieres (MAKER) =====================

    /**
     * Cree ou modifie l'ordre, tant que les matieres ne sont pas sorties.
     *
     * @param envoyer true = demande le controle de la remise ; false = reste (ou revient) en brouillon
     */
    @Transactional
    public OrdreFabrication enregistrer(OrdreFabricationForm form, String username, boolean envoyer) {
        Utilisateur utilisateur = utilisateurConnecte.trouver(username);
        OrdreFabrication ordre;
        if (form.getId() == null) {
            Nomenclature recette = nomenclatureService.trouverParArticle(form.getArticleId());
            if (!recette.getArticle().isActif()) {
                throw new RegleMetierException("articleId", "Ce produit est désactivé");
            }
            ordre = new OrdreFabrication();
            ordre.setArticle(recette.getArticle());
            ordre.setCreePar(utilisateur);
            for (LigneNomenclature l : recette.getLignes()) {
                LigneOrdreFabrication ligne = new LigneOrdreFabrication();
                ligne.setArticle(l.getArticle());
                ligne.setQuantiteParUnite(l.getQuantite());
                ordre.ajouterLigne(ligne);
            }
        } else {
            ordre = verrouiller(form.getId());
            verifierAuteurAvantRemise(ordre, utilisateur, "modifier");
            verifierVersion(ordre, form.getVersion());
        }

        if (form.getDateOrdre().isAfter(LocalDate.now())) {
            throw new RegleMetierException("dateOrdre", "La date ne peut pas être dans le futur");
        }
        Ouvrier ouvrier = ouvrierService.trouver(form.getOuvrierId());
        boolean memeOuvrier = ordre.getOuvrier() != null && ordre.getOuvrier().getId().equals(ouvrier.getId());
        if (!ouvrier.isActif() && !memeOuvrier) {
            throw new RegleMetierException("ouvrierId", "Cet ouvrier est désactivé");
        }
        ordre.setOuvrier(ouvrier);
        ordre.setEntrepot(entrepotService.choisir(form.getEntrepotId(), ordre.getEntrepot(), "entrepotId"));
        ordre.setDateOrdre(form.getDateOrdre());
        ordre.setQuantitePrevue(form.getQuantitePrevue());
        ordre.setObservations(texte(form.getObservations()));
        appliquerRemises(form, ordre);

        ordre.setStatut(envoyer ? StatutFabrication.REMISE_A_VALIDER : StatutFabrication.BROUILLON);
        if (envoyer) {
            effacerRefus(ordre);
        }
        if (ordre.getNumero() == null) {
            ordre.setNumero(numerotationService.prochainNumero(NumerotationService.ORDRE_FABRICATION, form.getDateOrdre()));
        }
        return ordreRepository.save(ordre);
    }

    /** Envoie un brouillon en controle sans repasser par le formulaire. */
    @Transactional
    public OrdreFabrication envoyer(Long id, String username) {
        OrdreFabrication ordre = verrouiller(id);
        verifierAuteurAvantRemise(ordre, utilisateurConnecte.trouver(username), "envoyer en contrôle");
        ordre.setStatut(StatutFabrication.REMISE_A_VALIDER);
        effacerRefus(ordre);
        return ordre;
    }

    @Transactional
    public OrdreFabrication annuler(Long id, String username) {
        OrdreFabrication ordre = verrouiller(id);
        verifierAuteurAvantRemise(ordre, utilisateurConnecte.trouver(username), "annuler");
        ordre.setStatut(StatutFabrication.ANNULE);
        return ordre;
    }

    // ===================== Retour de l'ouvrier (MAKER) =====================

    @Transactional
    public OrdreFabrication saisirCloture(Long id, ClotureFabricationForm form, String username) {
        OrdreFabrication ordre = verrouiller(id);
        Utilisateur utilisateur = utilisateurConnecte.trouver(username);
        verifierCloturable(ordre, utilisateur);
        verifierVersion(ordre, form.getVersion());

        ordre.setQuantiteBonne(form.getQuantiteBonne());
        ordre.setQuantiteRatee(form.getQuantiteRatee());
        ordre.setEntrepotProduit(entrepotService.choisir(form.getEntrepotProduitId(), ordre.getEntrepotProduit(),
                "entrepotProduitId"));
        ordre.setMainOeuvre(form.getMainOeuvre() == null ? BigDecimal.ZERO : form.getMainOeuvre());
        ordre.setObservationsCloture(texte(form.getObservations()));
        appliquerRetours(form, ordre);

        ordre.setClotureSaisiePar(utilisateur);
        ordre.setDateSaisieCloture(LocalDateTime.now());
        ordre.setStatut(StatutFabrication.CLOTURE_A_VALIDER);
        effacerRefus(ordre);
        return ordre;
    }

    /** Leve une exception si l'utilisateur ne peut pas saisir (ou corriger) le retour de cet ordre. */
    public void verifierCloturable(OrdreFabrication ordre, String username) {
        verifierCloturable(ordre, utilisateurConnecte.trouver(username));
    }

    // ===================== Controle (CHECKER) =====================

    /**
     * Valide l'etape en attente, dans une seule transaction.
     *
     * @param version version affichee au controleur : refuse si l'ordre a change depuis
     */
    @Transactional
    public OrdreFabrication valider(Long id, Long version, String username) {
        OrdreFabrication ordre = verrouiller(id);
        Utilisateur validateur = verifierControle(ordre, version, username);
        if (ordre.getStatut() == StatutFabrication.REMISE_A_VALIDER) {
            validerRemise(ordre, validateur);
        } else {
            validerCloture(ordre, validateur);
        }
        return ordre;
    }

    /** Renvoie l'ordre a l'etape precedente (brouillon ou en cours), sans effet sur le stock. */
    @Transactional
    public OrdreFabrication refuser(Long id, Long version, String motif, String username) {
        OrdreFabrication ordre = verrouiller(id);
        Utilisateur validateur = verifierControle(ordre, version, username);
        if (motif == null || motif.isBlank()) {
            throw new RegleMetierException("Indiquez le motif du refus pour que l'auteur puisse corriger.");
        }
        ordre.setMotifRefus(motif.trim());
        ordre.setRefusePar(validateur);
        ordre.setStatut(ordre.getStatut() == StatutFabrication.REMISE_A_VALIDER
                ? StatutFabrication.BROUILLON : StatutFabrication.EN_COURS);
        return ordre;
    }

    private void validerRemise(OrdreFabrication ordre, Utilisateur validateur) {
        for (LigneOrdreFabrication ligne : parArticle(ordre)) {
            MouvementStock sortie = stockService.sortirFabrication(ligne.getArticle(), ligne.getQuantiteRemise(),
                    ordre, validateur);
            ligne.setCoutUnitaire(sortie.getCoutUnitaire());
        }
        ordre.setRemiseValideePar(validateur);
        ordre.setDateRemise(LocalDateTime.now());
        ordre.setStatut(StatutFabrication.EN_COURS);
    }

    private void validerCloture(OrdreFabrication ordre, Utilisateur validateur) {
        for (LigneOrdreFabrication ligne : parArticle(ordre)) {
            if (ligne.getQuantiteRendue().signum() > 0) {
                stockService.retourMatiere(ligne.getArticle(), ligne.getQuantiteRendue(), ligne.getCoutUnitaire(),
                        ordre, validateur);
            }
        }
        BigDecimal coutRevient = ordre.calculerCoutRevient();
        if (coutRevient != null) { // sinon tout est rate : rien n'entre en stock, le cout est une perte
            stockService.entrerFabrication(ordre.getArticle(), ordre.getQuantiteBonne(), coutRevient, ordre, validateur);
        }
        ordre.setCoutMatieres(ordre.getValeurConsommee().setScale(2, RoundingMode.HALF_UP));
        ordre.setCoutRevientUnitaire(coutRevient);
        ordre.setClotureValideePar(validateur);
        ordre.setDateCloture(LocalDateTime.now());
        ordre.setStatut(StatutFabrication.TERMINE);
    }

    // ===================== Regles =====================

    /** Verrouille l'ordre AVANT d'en charger le detail : le statut lu est a jour. */
    private OrdreFabrication verrouiller(Long id) {
        ordreRepository.findPourMiseAJour(id);
        return trouverAvecDetails(id);
    }

    /** Toujours le meme ordre de verrouillage des stocks : deux ordres simultanes ne se bloquent pas. */
    private static List<LigneOrdreFabrication> parArticle(OrdreFabrication ordre) {
        return ordre.getLignes().stream().sorted(Comparator.comparing(l -> l.getArticle().getId())).toList();
    }

    private static void effacerRefus(OrdreFabrication ordre) {
        ordre.setMotifRefus(null);
        ordre.setRefusePar(null);
    }

    private static void verifierVersion(OrdreFabrication ordre, Long version) {
        if (version != null && !version.equals(ordre.getVersion())) {
            throw new RegleMetierException("L'ordre a été modifié entre-temps. Rechargez la page et vérifiez-le à nouveau.");
        }
    }

    private static void verifierAuteurAvantRemise(OrdreFabrication ordre, Utilisateur utilisateur, String action) {
        if (!ordre.getStatut().isAvantRemise()) {
            throw new RegleMetierException("L'ordre " + ordre.getNumero() + " est "
                    + ordre.getStatut().getLibelle().toLowerCase() + " : impossible de l'" + action + ".");
        }
        if (!ordre.getCreePar().getId().equals(utilisateur.getId())) {
            throw new RegleMetierException("Seul l'auteur de l'ordre (" + ordre.getCreePar().getNomComplet()
                    + ") peut l'" + action + ".");
        }
    }

    /** Un retour deja envoye en controle ne se corrige que par son auteur. */
    private static void verifierCloturable(OrdreFabrication ordre, Utilisateur utilisateur) {
        if (ordre.getStatut() != StatutFabrication.EN_COURS && ordre.getStatut() != StatutFabrication.CLOTURE_A_VALIDER) {
            throw new RegleMetierException("L'ordre " + ordre.getNumero() + " est "
                    + ordre.getStatut().getLibelle().toLowerCase() + " : le retour de l'ouvrier ne peut pas être saisi.");
        }
        if (ordre.getStatut() == StatutFabrication.CLOTURE_A_VALIDER
                && !ordre.getClotureSaisiePar().getId().equals(utilisateur.getId())) {
            throw new RegleMetierException("Seul l'auteur de la clôture (" + ordre.getClotureSaisiePar().getNomComplet()
                    + ") peut la corriger.");
        }
    }

    /** Principe des 4 yeux : le controleur n'est pas celui qui a saisi l'etape a controler. */
    private Utilisateur verifierControle(OrdreFabrication ordre, Long version, String username) {
        if (!ordre.getStatut().isAValider()) {
            throw new RegleMetierException("L'ordre " + ordre.getNumero() + " est "
                    + ordre.getStatut().getLibelle().toLowerCase() + " : rien à contrôler.");
        }
        Utilisateur auteur = ordre.getStatut() == StatutFabrication.REMISE_A_VALIDER
                ? ordre.getCreePar() : ordre.getClotureSaisiePar();
        Utilisateur controleur = utilisateurConnecte.controleur(username, "Vous ne pouvez pas valider ou refuser votre "
                + "propre saisie : elle doit être contrôlée par une autre personne.", auteur);
        verifierVersion(ordre, version);
        return controleur;
    }

    /** Quantites remises saisies ; une matiere absente du formulaire prend le besoin de la recette. */
    private static void appliquerRemises(OrdreFabricationForm form, OrdreFabrication ordre) {
        Map<Long, LigneOrdreFabrication> lignes = ordre.getLignes().stream()
                .collect(Collectors.toMap(l -> l.getArticle().getId(), Function.identity()));
        for (LigneRemiseForm saisie : form.getLignes()) {
            LigneOrdreFabrication ligne = lignes.remove(saisie.getArticleId());
            if (ligne == null) {
                throw new RegleMetierException("Les matières ne correspondent plus à la nomenclature. Rechargez la page.");
            }
            ligne.setQuantiteRemise(saisie.getQuantiteRemise());
        }
        for (LigneOrdreFabrication ligne : lignes.values()) {
            if (ligne.getQuantiteBesoin().signum() == 0) {
                throw new RegleMetierException("quantitePrevue", "Quantité trop petite pour la recette");
            }
            ligne.setQuantiteRemise(ligne.getQuantiteBesoin());
        }
    }

    private void appliquerRetours(ClotureFabricationForm form, OrdreFabrication ordre) {
        Map<Long, LigneOrdreFabrication> lignes = ordre.getLignes().stream()
                .collect(Collectors.toMap(LigneOrdreFabrication::getId, Function.identity()));
        for (int i = 0; i < form.getLignes().size(); i++) {
            LigneClotureForm saisie = form.getLignes().get(i);
            LigneOrdreFabrication ligne = lignes.remove(saisie.getLigneId());
            if (ligne == null) {
                throw new RegleMetierException("Ligne inconnue ou en double. Rechargez la page.");
            }
            String champ = "lignes[" + i + "]";
            if (saisie.getQuantiteRendue().compareTo(ligne.getQuantiteRemise()) > 0) {
                throw new RegleMetierException(champ + ".quantiteRendue",
                        "Maximum " + Nombres.sansZeros(ligne.getQuantiteRemise()) + " (quantité remise)");
            }
            ligne.setQuantiteRendue(saisie.getQuantiteRendue());
            if (ligne.getEcart().signum() == 0) {
                ligne.setMotifEcart(null);
            } else {
                MotifEcart motif = referentielService.choisirMotifEcart(saisie.getMotifId(), ligne.getMotifEcart(),
                        champ + ".motifId");
                if (motif.isCommentaireObligatoire() && texte(saisie.getCommentaire()) == null) {
                    throw new RegleMetierException(champ + ".commentaire", "Précisez l'écart en commentaire");
                }
                ligne.setMotifEcart(motif);
            }
            ligne.setCommentaire(texte(saisie.getCommentaire()));
        }
        if (!lignes.isEmpty()) {
            throw new RegleMetierException("Il manque des matières dans la saisie. Rechargez la page.");
        }
    }

    private static String texte(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
