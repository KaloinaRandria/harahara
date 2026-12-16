package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.Creance;
import mg.working.harahara.dto.FiltrePeriode;
import mg.working.harahara.dto.LigneVenteForm;
import mg.working.harahara.dto.VenteForm;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.Client;
import mg.working.harahara.entity.LigneVente;
import mg.working.harahara.entity.MouvementStock;
import mg.working.harahara.entity.Parametre;
import mg.working.harahara.entity.StatutVente;
import mg.working.harahara.entity.TypeArticle;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.entity.Vente;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.ArticleRepository;
import mg.working.harahara.repository.ClientRepository;
import mg.working.harahara.repository.VenteRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Ventes : saisie par le vendeur (a la piece ou au conditionnement, ligne par ligne), controle
 * par un CHECKER si la remise depasse le plafond, si le prix est sous le CMUP ou si le plafond
 * de credit du client est depasse, puis
 * validation = facture numerotee + sortie de stock en unites de stock.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VenteService {

    private final VenteRepository venteRepository;
    private final ClientRepository clientRepository;
    private final ArticleRepository articleRepository;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final ParametreService parametreService;
    private final StockService stockService;
    private final NumerotationService numerotationService;

    // ===================== Lecture =====================

    public Page<Vente> rechercher(String texte, StatutVente statut, FiltrePeriode periode, Pageable pageable) {
        return venteRepository.rechercher(texte == null ? "" : texte.trim(), statut,
                periode.debutRequete(), periode.finRequete(), pageable);
    }

    /** Factures validees avec un reste a payer. */
    public Page<Vente> rechercherImpayees(String texte, FiltrePeriode periode, Pageable pageable) {
        return venteRepository.rechercherImpayees(texte == null ? "" : texte.trim(), StatutVente.VALIDEE,
                periode.debutRequete(), periode.finRequete(), pageable);
    }

    /** Reste a payer cumule des factures validees du client. */
    public BigDecimal encoursClient(Long clientId) {
        return venteRepository.encoursClient(clientId);
    }

    /** Creances de tous les clients a ce jour. */
    public List<Creance> creances() {
        return venteRepository.creances(StatutVente.VALIDEE);
    }

    /** Encours par identifiant de client, en une seule requete ; un client absent ne doit rien. */
    public Map<Long, BigDecimal> encoursClients(List<Client> clients) {
        if (clients.isEmpty()) {
            return Map.of();
        }
        return venteRepository.encoursClients(clients.stream().map(Client::getId).toList(), StatutVente.VALIDEE).stream()
                .collect(Collectors.toMap(l -> (Long) l[0], l -> (BigDecimal) l[1]));
    }

    public Page<Vente> impayeesClient(Long clientId, Pageable pageable) {
        return venteRepository.impayeesClient(clientId, StatutVente.VALIDEE, pageable);
    }

    public Vente trouverAvecDetails(Long id) {
        return venteRepository.findAvecDetails(id).orElseThrow(() -> new ElementIntrouvableException("Vente", id));
    }

    public long nombreAValider() {
        return venteRepository.countByStatut(StatutVente.A_VALIDER);
    }

    public VenteForm versFormulaire(Vente vente) {
        VenteForm form = new VenteForm();
        form.setId(vente.getId());
        form.setVersion(vente.getVersion());
        form.setClientId(vente.getClient().getId());
        form.setObservations(vente.getObservations());
        vente.getLignes().forEach(l -> form.getLignes().add(
                new LigneVenteForm(l.getArticle().getId(), l.isConditionnee(),
                        Nombres.sansZeros(l.getQuantite()),
                        l.isPrixNegocie() ? Nombres.sansZeros(l.getPrixUnitaireHt()) : null)));
        return form;
    }

    /** Articles vendables : actifs, produit fini ou negoce, avec un prix de vente a l'unite. */
    public List<Article> articlesVendables() {
        return articleRepository.findByActifTrueAndTypeInOrderByDesignationAsc(
                        Arrays.stream(TypeArticle.values()).filter(TypeArticle::isVendable).toList())
                .stream().filter(Article::isVendable).toList();
    }

    // ===================== Saisie (vendeur) =====================

    /** Cree ou met a jour un brouillon. Les prix catalogue sont relus dans le catalogue. */
    @Transactional
    public Vente enregistrer(VenteForm form, String username) {
        Utilisateur utilisateur = utilisateurConnecte.trouver(username);
        Vente vente;
        if (form.getId() == null) {
            vente = new Vente();
            vente.setVendeur(utilisateur);
        } else {
            vente = trouverAvecDetails(form.getId());
            verifierAuteur(vente, utilisateur, "modifier");
            if (!vente.isModifiable()) {
                throw new RegleMetierException("Seul un brouillon peut être modifié.");
            }
            if (form.getVersion() != null && !form.getVersion().equals(vente.getVersion())) {
                throw new RegleMetierException("La vente a été modifiée entre-temps. Rechargez la page.");
            }
        }

        Client client = clientRepository.findById(form.getClientId())
                .orElseThrow(() -> new RegleMetierException("clientId", "Client introuvable"));
        boolean memeClient = vente.getClient() != null && vente.getClient().getId().equals(client.getId());
        if (!client.isActif() && !memeClient) {
            throw new RegleMetierException("clientId", "Ce client est désactivé");
        }

        vente.setClient(client);
        vente.setObservations(texte(form.getObservations()));
        vente.setTauxTva(parametreService.obtenir().getTauxTva());
        vente.setDateVente(LocalDate.now());
        synchroniserLignes(form.getLignes(), vente);
        vente.recalculerTotaux();
        return venteRepository.save(vente);
    }

    @Transactional
    public void supprimer(Long id, String username) {
        Vente vente = trouverAvecDetails(id);
        verifierAuteur(vente, utilisateurConnecte.trouver(username), "supprimer");
        if (!vente.isModifiable()) {
            throw new RegleMetierException("Seul un brouillon peut être supprimé. Une facture se corrige par un avoir.");
        }
        venteRepository.delete(vente);
    }

    /**
     * Le vendeur valide sa vente : facturee immediatement si tout est dans les regles,
     * sinon envoyee en controle (A_VALIDER) avec le motif.
     */
    @Transactional
    public Vente soumettre(Long id, String username) {
        Vente vente = trouverAvecDetails(id);
        Utilisateur vendeur = utilisateurConnecte.trouver(username);
        verifierAuteur(vente, vendeur, "valider");
        if (vente.getStatut() != StatutVente.BROUILLON) {
            throw new RegleMetierException("Cette vente n'est plus un brouillon.");
        }
        if (vente.getLignes().isEmpty()) {
            throw new RegleMetierException("La vente ne contient aucun article.");
        }
        verifierDisponibilite(vente);

        List<String> motifs = motifsDeControle(vente);
        if (!motifs.isEmpty()) {
            vente.setStatut(StatutVente.A_VALIDER);
            vente.setMotifControle(String.join("\n", motifs));
            vente.setCommentaireControle(null);
            vente.setControleur(null);
            vente.setDateControle(null);
            return vente;
        }
        return finaliser(vente, vendeur);
    }

    // ===================== Controle (CHECKER) =====================

    @Transactional
    public Vente approuver(Long id, String commentaire, String username) {
        Vente vente = trouverAvecDetails(id);
        Utilisateur controleur = verifierControle(vente, username);
        vente.setControleur(controleur);
        vente.setDateControle(LocalDateTime.now());
        vente.setCommentaireControle(texte(commentaire));
        return finaliser(vente, controleur);
    }

    /** Refus : retour en brouillon avec le commentaire, pour que le vendeur corrige. */
    @Transactional
    public Vente refuser(Long id, String commentaire, String username) {
        Vente vente = trouverAvecDetails(id);
        Utilisateur controleur = verifierControle(vente, username);
        if (texte(commentaire) == null) {
            throw new RegleMetierException("Indiquez pourquoi la vente est refusée, pour que le vendeur puisse la corriger.");
        }
        vente.setStatut(StatutVente.BROUILLON);
        vente.setControleur(controleur);
        vente.setDateControle(LocalDateTime.now());
        vente.setCommentaireControle(commentaire.trim());
        return vente;
    }

    // ===================== Facturation =====================

    /**
     * Validation definitive : sortie de stock en unites de stock (verrouillee, jamais negative),
     * couts figes au CMUP, marge calculee, numero de facture attribue. Tout ou rien.
     */
    private Vente finaliser(Vente vente, Utilisateur utilisateur) {
        // Numero et statut poses ensemble AVANT les requetes de stock : Hibernate peut enregistrer
        // la vente a tout moment et la base exige « VALIDEE <=> numero renseigne ».
        // En cas d'echec plus loin (stock insuffisant), toute la transaction est annulee.
        vente.setDateVente(LocalDate.now());
        vente.setNumero(numerotationService.prochainNumero(NumerotationService.FACTURE, vente.getDateVente()));
        vente.setStatut(StatutVente.VALIDEE);
        vente.setDateValidation(LocalDateTime.now());

        // Verrous toujours pris dans le meme ordre (id d'article) : pas d'interblocage entre deux ventes
        List<LigneVente> lignes = new ArrayList<>(vente.getLignes());
        lignes.sort(Comparator.comparing((LigneVente l) -> l.getArticle().getId())
                .thenComparing(LigneVente::getQuantiteParUnite));
        for (LigneVente ligne : lignes) {
            MouvementStock sortie = stockService.sortirVente(ligne.getArticle(), ligne.getQuantiteEnStock(),
                    vente, utilisateur);
            ligne.setCoutUnitaire(sortie.getCoutUnitaire());
        }
        vente.recalculerTotaux();
        vente.figerMarge();
        return vente;
    }

    // ===================== Regles =====================

    /**
     * Raisons qui imposent un controle : remise au-dela du plafond vendeur, prix net
     * (ramene a l'unite de stock) inferieur au CMUP, plafond de credit du client depasse.
     */
    public List<String> motifsDeControle(Vente vente) {
        Parametre parametre = parametreService.obtenir();
        Map<Long, BigDecimal> cmups = stockService.cmups(
                vente.getLignes().stream().map(l -> l.getArticle().getId()).toList());
        List<String> motifs = new ArrayList<>();
        for (LigneVente l : vente.getLignes()) {
            String ref = l.getArticle().getReference() + " (" + l.getUniteVente().getLibelle().toLowerCase() + ")";
            if (l.getRemisePct().compareTo(parametre.getRemiseMaxVendeur()) > 0) {
                motifs.add(ref + " : remise de " + l.getRemisePct().stripTrailingZeros().toPlainString()
                        + " % (plafond vendeur " + parametre.getRemiseMaxVendeur().stripTrailingZeros().toPlainString() + " %)");
            }
            BigDecimal cmup = cmups.get(l.getArticle().getId());
            if (cmup != null && l.getPrixNetParUniteStock().compareTo(cmup) < 0) {
                motifs.add(ref + " : prix net inférieur au coût moyen (vente à perte)");
            }
        }
        // Plafond de credit : seulement pour les clients autorises a payer a credit (plafond > 0).
        // Plafond 0 = paiement comptant, encaisse au moment de la vente.
        Client client = vente.getClient();
        if (!client.isComptoir() && client.isCreditAutorise()) {
            BigDecimal encours = venteRepository.encoursClient(client.getId());
            BigDecimal apres = encours.add(vente.getTotalTtc());
            if (apres.compareTo(client.getPlafondCredit()) > 0) {
                motifs.add("Plafond de crédit dépassé : encours " + Montants.ariary(encours) + " + cette vente "
                        + Montants.ariary(vente.getTotalTtc()) + " > plafond " + Montants.ariary(client.getPlafondCredit()));
            }
        }
        return motifs;
    }

    /** Quantites demandees, cumulees par article en unites de stock (piece + paquet), contre le disponible. */
    private void verifierDisponibilite(Vente vente) {
        Map<Article, BigDecimal> demandes = new LinkedHashMap<>();
        for (LigneVente l : vente.getLignes()) {
            demandes.merge(l.getArticle(), l.getQuantiteEnStock(), BigDecimal::add);
        }
        Map<Long, BigDecimal> dispo = stockService.disponibles(demandes.keySet().stream().map(Article::getId).toList());
        demandes.forEach((article, demande) -> {
            BigDecimal disponible = dispo.getOrDefault(article.getId(), BigDecimal.ZERO);
            if (disponible.compareTo(demande) < 0) {
                String unite = article.getUnite().getLibelle().toLowerCase();
                throw new RegleMetierException("Stock insuffisant pour " + article.getReference() + " : "
                        + disponible.stripTrailingZeros().toPlainString() + " " + unite + "(s) disponible(s), "
                        + demande.stripTrailingZeros().toPlainString() + " demandée(s).");
            }
        });
    }

    /**
     * Met a jour les lignes existantes (meme article, meme unite), ajoute les nouvelles et supprime
     * les absentes. Un article peut figurer deux fois : une ligne a la piece, une au paquet.
     * L'unite vendue et la contenance sont figees sur la ligne ; le prix catalogue est relu.
     */
    private void synchroniserLignes(List<LigneVenteForm> saisies, Vente vente) {
        Set<String> vues = new HashSet<>();
        for (int i = 0; i < saisies.size(); i++) {
            if (!vues.add(cle(saisies.get(i).getArticleId(), saisies.get(i).isConditionnement()))) {
                throw new RegleMetierException("lignes[" + i + "].articleId",
                        "Article déjà présent dans la même unité sur une autre ligne : modifiez plutôt sa quantité");
            }
        }
        Set<Long> ids = saisies.stream().map(LigneVenteForm::getArticleId).collect(Collectors.toSet());
        Map<Long, Article> articles = articleRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Article::getId, Function.identity()));
        Map<String, LigneVente> existantes = vente.getLignes().stream()
                .collect(Collectors.toMap(l -> cle(l.getArticle().getId(), l.isConditionnee()), Function.identity()));

        for (int i = 0; i < saisies.size(); i++) {
            LigneVenteForm saisie = saisies.get(i);
            String champ = "lignes[" + i + "]";
            Article article = articles.get(saisie.getArticleId());
            if (article == null) {
                throw new RegleMetierException(champ + ".articleId", "Article introuvable");
            }
            verifierVendable(article, champ + ".articleId");
            boolean paquet = saisie.isConditionnement();
            if (paquet && !article.isAchatParConditionnement()) {
                throw new RegleMetierException(champ + ".conditionnement",
                        article.getDesignation() + " n'a pas de conditionnement : il se vend à l'unité");
            }
            if (paquet && !estEntier(saisie.getQuantite())) {
                String unite = article.getUniteAchat().getLibelle().toLowerCase();
                throw new RegleMetierException(champ + ".quantite",
                        "Un " + unite + " se vend entier : saisissez un nombre entier de " + unite + "s");
            }
            BigDecimal prixCatalogue = paquet ? article.getPrixConditionnementEffectif() : article.getPrixVenteHt();
            if (saisie.getPrixNegocie() != null && saisie.getPrixNegocie().compareTo(prixCatalogue) > 0) {
                throw new RegleMetierException(champ + ".prixNegocie",
                        "Le prix négocié ne peut pas dépasser le prix catalogue (" + Montants.ariary(prixCatalogue) + ")");
            }

            LigneVente ligne = existantes.get(cle(article.getId(), paquet));
            if (ligne == null) {
                ligne = new LigneVente();
                ligne.setArticle(article);
                vente.ajouterLigne(ligne);
            }
            // l'unite et la contenance suivent l'article tant que la vente est un brouillon
            ligne.setUniteVente(paquet ? article.getUniteAchat() : article.getUnite());
            ligne.setQuantiteParUnite(paquet ? article.getQuantiteParUniteAchat() : BigDecimal.ONE);
            ligne.appliquer(prixCatalogue, saisie.getPrixNegocie(), saisie.getQuantite());
        }
        vente.getLignes().removeIf(l -> !vues.contains(cle(l.getArticle().getId(), l.isConditionnee())));
    }

    private static String cle(Long articleId, boolean conditionnement) {
        return articleId + (conditionnement ? ":paquet" : ":unite");
    }

    private static void verifierVendable(Article article, String champ) {
        if (!article.isActif()) {
            throw new RegleMetierException(champ, "L'article " + article.getReference() + " est désactivé");
        }
        if (!article.getType().isVendable()) {
            throw new RegleMetierException(champ, article.getDesignation() + " est une "
                    + article.getType().getLibelle().toLowerCase() + " : elle part en fabrication et ne se vend pas");
        }
        if (article.getPrixVenteHt() == null) {
            throw new RegleMetierException(champ, "L'article " + article.getReference() + " n'a pas encore de prix de vente");
        }
    }

    /** Seul le vendeur qui a cree la vente peut la modifier, supprimer ou valider. */
    private void verifierAuteur(Vente vente, Utilisateur utilisateur, String action) {
        if (!vente.getVendeur().getId().equals(utilisateur.getId())) {
            throw new RegleMetierException("Seul le vendeur qui a saisi la vente ("
                    + vente.getVendeur().getNomComplet() + ") peut la " + action + ".");
        }
    }

    /** Principe des 4 yeux : le controleur doit etre different du vendeur. */
    private Utilisateur verifierControle(Vente vente, String username) {
        if (vente.getStatut() != StatutVente.A_VALIDER) {
            throw new RegleMetierException("Cette vente n'attend pas de contrôle.");
        }
        return utilisateurConnecte.controleur(username, "Vous ne pouvez pas contrôler votre propre vente : "
                + "elle doit être approuvée par une autre personne.", vente.getVendeur());
    }

    private static boolean estEntier(BigDecimal valeur) {
        return valeur.signum() == 0 || valeur.stripTrailingZeros().scale() <= 0;
    }

    private static String texte(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
