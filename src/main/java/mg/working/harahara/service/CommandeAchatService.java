package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.CommandeAchatForm;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.LigneCommandeForm;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.CommandeAchat;
import mg.working.harahara.entity.Fournisseur;
import mg.working.harahara.entity.LigneCommandeAchat;
import mg.working.harahara.entity.StatutCommande;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.ArticleRepository;
import mg.working.harahara.repository.CommandeAchatRepository;
import mg.working.harahara.repository.CommandeAchatSpecifications;
import mg.working.harahara.repository.DetteFournisseurRepository;
import mg.working.harahara.repository.FournisseurRepository;
import mg.working.harahara.repository.ReceptionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static mg.working.harahara.repository.CommandeAchatSpecifications.commandeeEntre;
import static mg.working.harahara.repository.CommandeAchatSpecifications.enRetard;
import static mg.working.harahara.repository.CommandeAchatSpecifications.fournisseur;
import static mg.working.harahara.repository.CommandeAchatSpecifications.numeroContient;
import static mg.working.harahara.repository.CommandeAchatSpecifications.statut;

/**
 * Commandes d'achat aux fournisseurs locaux. Pas de maker / checker ici : le double
 * controle se fait a la reception, qui seule fait bouger le stock.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CommandeAchatService {

    private final CommandeAchatRepository commandeRepository;
    private final FournisseurRepository fournisseurRepository;
    private final ArticleRepository articleRepository;
    private final ReceptionRepository receptionRepository;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final NumerotationService numerotationService;
    private final ParametreService parametreService;
    private final DetteFournisseurRepository detteRepository;

    // ===================== Lecture =====================

    public Page<CommandeAchat> rechercher(String numero, StatutCommande statutFiltre, Long fournisseurId,
                                          boolean seulementEnRetard, FiltrePeriode periode, Pageable pageable) {
        return commandeRepository.findAll(CommandeAchatSpecifications.tous(
                numeroContient(numero), statut(statutFiltre), fournisseur(fournisseurId),
                enRetard(seulementEnRetard), commandeeEntre(periode.du(), periode.au())), pageable);
    }

    public CommandeAchat trouverAvecDetails(Long id) {
        return commandeRepository.findAvecDetails(id)
                .orElseThrow(() -> new ElementIntrouvableException("Commande", id));
    }

    /** Modifiable : brouillon ou commandee, et aucune reception saisie (meme non validee). */
    public boolean estModifiable(CommandeAchat commande) {
        return commande.isModifiable() && !receptionRepository.existsByCommandeId(commande.getId());
    }

    /** Annulable : rien n'est entre en stock et aucune reception n'attend de controle ou de correction. */
    public boolean estAnnulable(CommandeAchat commande) {
        return commande.isModifiable() && !receptionRepository.existeEnAttente(commande.getId());
    }

    /** Pre-remplit le formulaire de modification a partir de la commande. */
    public CommandeAchatForm versFormulaire(CommandeAchat commande) {
        CommandeAchatForm form = new CommandeAchatForm();
        form.setId(commande.getId());
        form.setVersion(commande.getVersion());
        form.setFournisseurId(commande.getFournisseur().getId());
        form.setDateCommande(commande.getDateCommande());
        form.setDateLivraisonPrevue(commande.getDateLivraisonPrevue());
        form.setObservations(commande.getObservations());
        form.setDelaiPaiementJours(commande.getDelaiPaiementJours());
        form.setLignes(commande.getLignes().stream()
                .map(l -> new LigneCommandeForm(l.getArticle().getId(),
                        Nombres.sansZeros(l.getQuantiteCommandee()), Nombres.sansZeros(l.getPrixUnitaire())))
                .collect(Collectors.toList()));
        return form;
    }

    // ===================== Ecriture =====================

    /** Cree une commande en BROUILLON avec un nouveau numero. */
    @Transactional
    public CommandeAchat creer(CommandeAchatForm form, String username) {
        Utilisateur createur = utilisateurConnecte.trouver(username);

        CommandeAchat commande = new CommandeAchat();
        commande.setCreePar(createur);
        // taux fige : la dette fournisseur ne bouge pas si le parametre global change
        commande.setTauxTva(parametreService.obtenir().getTauxTva());
        appliquer(form, commande);
        commande.setNumero(numerotationService.prochainNumero(NumerotationService.COMMANDE_ACHAT, form.getDateCommande()));
        return commandeRepository.save(commande);
    }

    @Transactional
    public CommandeAchat modifier(Long id, CommandeAchatForm form) {
        CommandeAchat commande = verrouiller(id);
        if (!commande.isModifiable()) {
            throw new RegleMetierException("La commande " + commande.getNumero() + " ("
                    + commande.getStatut().getLibelle() + ") n'est plus modifiable.");
        }
        if (!estModifiable(commande)) {
            throw new RegleMetierException("La commande " + commande.getNumero()
                    + " n'est plus modifiable : une réception a déjà été saisie.");
        }
        if (form.getVersion() != null && !form.getVersion().equals(commande.getVersion())) {
            throw new RegleMetierException("La commande a été modifiée par un autre utilisateur pendant votre saisie. "
                    + "Rechargez la page pour voir la dernière version.");
        }
        appliquer(form, commande);
        return commande;
    }

    /** BROUILLON -> COMMANDEE : la commande est envoyee au fournisseur. */
    @Transactional
    public CommandeAchat passer(Long id) {
        CommandeAchat commande = trouverAvecDetails(id);
        if (commande.getStatut() != StatutCommande.BROUILLON) {
            throw new RegleMetierException("Seule une commande en brouillon peut être passée.");
        }
        if (commande.getLignes().isEmpty()) {
            throw new RegleMetierException("La commande ne contient aucun article.");
        }
        commande.setStatut(StatutCommande.COMMANDEE);
        return commande;
    }

    /**
     * Alerte (jamais bloquante) quand le fournisseur a un plafond de credit et que son encours
     * + le TTC de cette commande le depasse ; null sinon. Appelee au passage de la commande.
     */
    public String alertePlafond(CommandeAchat commande) {
        BigDecimal plafond = commande.getFournisseur().getPlafondCredit();
        if (plafond == null) {
            return null;
        }
        BigDecimal encours = detteRepository.resteFournisseur(commande.getFournisseur().getId(), LocalDate.now());
        BigDecimal total = encours.add(commande.getMontantTtc());
        if (total.compareTo(plafond) <= 0) {
            return null;
        }
        return "Plafond de crédit de " + commande.getFournisseur().getNom() + " dépassé : "
                + Montants.ariary(encours) + " déjà dû + " + Montants.ariary(commande.getMontantTtc())
                + " pour cette commande, pour un plafond de " + Montants.ariary(plafond) + ".";
    }

    /** BROUILLON ou COMMANDEE, rien recu -> ANNULEE. */
    @Transactional
    public CommandeAchat annuler(Long id) {
        CommandeAchat commande = verrouiller(id);
        if (!commande.isModifiable()) {
            throw new RegleMetierException("La commande " + commande.getNumero() + " ne peut plus être annulée.");
        }
        verifierAucuneReceptionEnAttente(commande, "annulée");
        commande.setStatut(StatutCommande.ANNULEE);
        return commande;
    }

    /**
     * Partiellement recue -> CLOTUREE : le reste ne sera jamais livre.
     * Les quantites recues et le stock ne changent pas.
     */
    @Transactional
    public CommandeAchat cloturer(Long id) {
        CommandeAchat commande = verrouiller(id);
        if (commande.getStatut() != StatutCommande.PARTIELLEMENT_RECUE) {
            throw new RegleMetierException("Seule une commande partiellement reçue peut être clôturée.");
        }
        verifierAucuneReceptionEnAttente(commande, "clôturée");
        commande.setStatut(StatutCommande.CLOTUREE);
        return commande;
    }

    /** Verrouille la commande puis la charge : une reception ne peut pas etre saisie ou validee en meme temps. */
    private CommandeAchat verrouiller(Long id) {
        commandeRepository.findPourMiseAJour(id);
        return trouverAvecDetails(id);
    }

    private void verifierAucuneReceptionEnAttente(CommandeAchat commande, String action) {
        if (receptionRepository.existeEnAttente(commande.getId())) {
            throw new RegleMetierException("La commande " + commande.getNumero() + " ne peut pas être " + action
                    + " : une réception attend une validation ou une correction.");
        }
    }

    // ===================== Regles de saisie =====================

    private void appliquer(CommandeAchatForm form, CommandeAchat commande) {
        if (form.getDateLivraisonPrevue().isBefore(form.getDateCommande())) {
            throw new RegleMetierException("dateLivraisonPrevue",
                    "La livraison prévue ne peut pas précéder la date de commande");
        }

        Fournisseur fournisseur = fournisseurRepository.findById(form.getFournisseurId())
                .orElseThrow(() -> new RegleMetierException("fournisseurId", "Fournisseur introuvable"));
        boolean memeFournisseur = commande.getFournisseur() != null
                && commande.getFournisseur().getId().equals(fournisseur.getId());
        if (!fournisseur.isActif() && !memeFournisseur) {
            throw new RegleMetierException("fournisseurId", "Ce fournisseur est désactivé");
        }

        commande.setFournisseur(fournisseur);
        // delai saisi, sinon celui du fournisseur (recopie a la creation ou au changement de fournisseur)
        if (form.getDelaiPaiementJours() != null) {
            commande.setDelaiPaiementJours(form.getDelaiPaiementJours());
        } else if (!memeFournisseur) {
            commande.setDelaiPaiementJours(fournisseur.getDelaiPaiementJours());
        }
        commande.setDateCommande(form.getDateCommande());
        commande.setDateLivraisonPrevue(form.getDateLivraisonPrevue());
        commande.setObservations(form.getObservations() == null || form.getObservations().isBlank()
                ? null : form.getObservations().trim());

        synchroniserLignes(form.getLignes(), commande);
        commande.recalculerMontantTotal();
    }

    /**
     * Met a jour les lignes existantes (meme article), ajoute les nouvelles et supprime les absentes.
     * On ne vide pas la liste : la contrainte unique (commande, article) serait violee
     * car Hibernate insere avant de supprimer.
     * Le conditionnement de l'article est fige sur une nouvelle ligne et conserve ensuite.
     */
    private void synchroniserLignes(List<LigneCommandeForm> saisies, CommandeAchat commande) {
        Set<Long> dejaVus = new HashSet<>();
        for (int i = 0; i < saisies.size(); i++) {
            if (!dejaVus.add(saisies.get(i).getArticleId())) {
                throw new RegleMetierException("lignes[" + i + "].articleId",
                        "Article déjà présent sur une autre ligne : modifiez plutôt sa quantité");
            }
        }

        Map<Long, LigneCommandeAchat> existantes = commande.getLignes().stream()
                .collect(Collectors.toMap(l -> l.getArticle().getId(), Function.identity()));
        Map<Long, Article> articles = articleRepository.findAllById(dejaVus).stream()
                .collect(Collectors.toMap(Article::getId, Function.identity()));

        for (int i = 0; i < saisies.size(); i++) {
            LigneCommandeForm saisie = saisies.get(i);
            String champ = "lignes[" + i + "]";
            Article article = articles.get(saisie.getArticleId());
            if (article == null) {
                throw new RegleMetierException(champ + ".articleId", "Article introuvable");
            }
            LigneCommandeAchat ligne = existantes.get(article.getId());
            if (ligne == null) {
                verifierAchetable(article, champ + ".articleId");
                ligne = new LigneCommandeAchat();
                ligne.setArticle(article);
                ligne.setUniteCommande(article.getUniteCommande());
                ligne.setQuantiteParUnite(article.getContenanceAchat());
                commande.ajouterLigne(ligne);
            }
            if (ligne.isConditionnee() && !estEntier(saisie.getQuantite())) {
                throw new RegleMetierException(champ + ".quantite", article.getDesignation()
                        + " s'achète par " + ligne.getUniteCommande().getLibelle().toLowerCase()
                        + " entier : saisissez un nombre entier de " + ligne.getUniteCommande().getLibelle().toLowerCase() + "s");
            }
            ligne.setQuantiteCommandee(saisie.getQuantite());
            ligne.setPrixUnitaire(saisie.getPrixUnitaire());
        }

        commande.getLignes().removeIf(l -> !dejaVus.contains(l.getArticle().getId()));
    }

    /** Nouvel article sur une commande : actif, et achetable (jamais un produit fini). */
    private static void verifierAchetable(Article article, String champ) {
        if (!article.isActif()) {
            throw new RegleMetierException(champ, "L'article " + article.getReference() + " est désactivé");
        }
        if (!article.getType().isAchetable()) {
            throw new RegleMetierException(champ, article.getDesignation() + " est un "
                    + article.getType().getLibelle().toLowerCase()
                    + " : il vient de la fabrication et ne se commande pas");
        }
    }

    private static boolean estEntier(BigDecimal valeur) {
        return valeur.signum() == 0 || valeur.stripTrailingZeros().scale() <= 0;
    }
}
