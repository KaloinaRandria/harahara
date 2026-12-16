package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.LigneReceptionForm;
import mg.working.harahara.dto.ReceptionForm;
import mg.working.harahara.entity.CommandeAchat;
import mg.working.harahara.entity.LigneCommandeAchat;
import mg.working.harahara.entity.LigneReception;
import mg.working.harahara.entity.Reception;
import mg.working.harahara.entity.StatutCommande;
import mg.working.harahara.entity.StatutReception;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.CommandeAchatRepository;
import mg.working.harahara.repository.ReceptionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Receptions des commandes d'achat (BR), avec double controle : un MAKER saisit, un CHECKER
 * (autre personne) valide ou rejette. Le stock n'est mis a jour qu'a la validation.
 * Toute ecriture verrouille d'abord la commande : saisies, validations, annulation et cloture
 * d'une meme commande s'executent l'une apres l'autre.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReceptionService {

    private final ReceptionRepository receptionRepository;
    private final CommandeAchatRepository commandeRepository;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final NumerotationService numerotationService;
    private final EntrepotService entrepotService;
    private final StockService stockService;

    // ===================== Lecture =====================

    public Page<Reception> rechercher(String texte, StatutReception statut, Pageable pageable) {
        return receptionRepository.rechercher(texte == null ? "" : texte.trim(), statut, pageable);
    }

    public Reception trouverAvecDetails(Long id) {
        return receptionRepository.findAvecDetails(id)
                .orElseThrow(() -> new ElementIntrouvableException("Réception", id));
    }

    public CommandeAchat commandeAvecDetails(Long commandeId) {
        return commandeRepository.findAvecDetails(commandeId)
                .orElseThrow(() -> new ElementIntrouvableException("Commande", commandeId));
    }

    public List<Reception> listerPourCommande(Long commandeId) {
        return receptionRepository.findByCommandeIdOrderByIdDesc(commandeId);
    }

    public long nombreAValider() {
        return receptionRepository.countByStatut(StatutReception.A_VALIDER);
    }

    public boolean aUneReceptionEnAttente(Long commandeId) {
        return receptionRepository.existeEnAttente(commandeId);
    }

    // ===================== Formulaires =====================

    /** Nouvelle reception : chaque ligne restante est pre-remplie avec la quantite attendue. */
    public ReceptionForm preparerNouvelle(Long commandeId) {
        CommandeAchat commande = commandeAvecDetails(commandeId);
        verifierReceptionnable(commande);
        ReceptionForm form = new ReceptionForm();
        form.setCommandeId(commande.getId());
        form.setEntrepotId(entrepotService.principal().getId());
        for (LigneCommandeAchat lc : commande.getLignes()) {
            if (lc.getQuantiteRestante().signum() > 0) {
                LigneReceptionForm l = new LigneReceptionForm();
                l.setLigneCommandeId(lc.getId());
                l.setQuantiteRecue(Nombres.sansZeros(lc.getQuantiteRestante()));
                form.getLignes().add(l);
            }
        }
        return form;
    }

    /** Lignes deja saisies + lignes de la commande encore attendues (a 0). */
    public ReceptionForm versFormulaire(Long id) {
        Reception reception = trouverAvecDetails(id);
        ReceptionForm form = new ReceptionForm();
        form.setId(reception.getId());
        form.setVersion(reception.getVersion());
        form.setCommandeId(reception.getCommande().getId());
        form.setEntrepotId(reception.getEntrepot().getId());
        form.setDateReception(reception.getDateReception());
        form.setObservations(reception.getObservations());

        Map<Long, LigneReception> saisies = parLigneCommande(reception);
        for (LigneCommandeAchat lc : reception.getCommande().getLignes()) {
            LigneReception existante = saisies.get(lc.getId());
            if (existante == null && lc.getQuantiteRestante().signum() == 0) {
                continue;
            }
            LigneReceptionForm l = new LigneReceptionForm();
            l.setLigneCommandeId(lc.getId());
            if (existante != null) {
                l.setQuantiteRecue(Nombres.sansZeros(existante.getQuantiteRecue()));
                l.setQuantiteRefusee(Nombres.sansZeros(existante.getQuantiteRefusee()));
                l.setCommentaire(existante.getCommentaire());
            }
            form.getLignes().add(l);
        }
        return form;
    }

    // ===================== Saisie (MAKER) =====================

    @Transactional
    public Reception enregistrer(ReceptionForm form, String username) {
        Utilisateur utilisateur = utilisateurConnecte.trouver(username);
        Reception reception;
        CommandeAchat commande;

        if (form.getId() == null) {
            commandeRepository.findPourMiseAJour(form.getCommandeId());
            commande = commandeAvecDetails(form.getCommandeId());
            verifierReceptionnable(commande);
            reception = new Reception();
            reception.setCommande(commande);
            reception.setSaisiPar(utilisateur);
        } else {
            reception = verrouiller(form.getId());
            commande = reception.getCommande();
            verifierAuteur(reception, utilisateur, "modifier");
            if (form.getVersion() != null && !form.getVersion().equals(reception.getVersion())) {
                throw new RegleMetierException("La réception a été modifiée entre-temps. Rechargez la page.");
            }
            // Une reception rejetee puis corrigee repart en validation
            reception.setStatut(StatutReception.A_VALIDER);
            reception.setMotifRejet(null);
            reception.setValidePar(null);
            reception.setDateValidation(null);
            reception.setDateSaisie(LocalDateTime.now());
        }

        if (form.getDateReception().isAfter(LocalDate.now())) {
            throw new RegleMetierException("dateReception", "La date de réception ne peut pas être dans le futur");
        }
        if (form.getDateReception().isBefore(commande.getDateCommande())) {
            throw new RegleMetierException("dateReception", "La réception ne peut pas précéder la commande");
        }
        reception.setDateReception(form.getDateReception());
        reception.setEntrepot(entrepotService.choisir(form.getEntrepotId(), reception.getEntrepot(), "entrepotId"));
        reception.setObservations(texte(form.getObservations()));
        appliquerLignes(form, commande, reception);

        if (reception.getNumero() == null) {
            reception.setNumero(numerotationService.prochainNumero(NumerotationService.RECEPTION, form.getDateReception()));
        }
        return receptionRepository.save(reception);
    }

    @Transactional
    public void supprimer(Long id, String username) {
        Reception reception = verrouiller(id);
        verifierAuteur(reception, utilisateurConnecte.trouver(username), "supprimer");
        receptionRepository.delete(reception);
    }

    // ===================== Controle (CHECKER) =====================

    /**
     * Valide la reception : quantites recues et statut de la commande, entree en stock convertie
     * en unites de stock. Tout se fait dans une seule transaction.
     */
    @Transactional
    public Reception valider(Long id, String username) {
        Reception reception = verrouiller(id);
        Utilisateur validateur = verifierControle(reception, username);
        CommandeAchat commande = reception.getCommande();
        if (!commande.getStatut().estEnAttente()) {
            throw new RegleMetierException("La commande " + commande.getNumero() + " est "
                    + commande.getStatut().getLibelle().toLowerCase() + " : la réception ne peut plus être validée.");
        }

        for (LigneReception ligne : reception.getLignes()) {
            BigDecimal quantite = ligne.getQuantiteRecue();
            if (quantite.signum() == 0) {
                continue; // tout refuse : rien n'entre en stock
            }
            LigneCommandeAchat lc = ligne.getLigneCommande();
            if (quantite.compareTo(lc.getQuantiteRestante()) > 0) {
                throw new RegleMetierException("Article " + lc.getArticle().getReference() + " : "
                        + Nombres.sansZeros(quantite) + " reçu(s) mais il n'en reste que "
                        + Nombres.sansZeros(lc.getQuantiteRestante())
                        + " à recevoir. Rejetez la réception pour correction.");
            }
            lc.setQuantiteRecue(lc.getQuantiteRecue().add(quantite));
            stockService.entrerAchat(lc.getArticle(), ligne.getQuantiteEnStock(), ligne.getCoutUnitaireStock(),
                    reception, validateur);
        }

        // Arrivage entierement refuse : rien n'est recu, la commande garde son statut
        if (commande.aDejaRecu()) {
            boolean toutRecu = commande.getLignes().stream().allMatch(l -> l.getQuantiteRestante().signum() == 0);
            commande.setStatut(toutRecu ? StatutCommande.RECUE : StatutCommande.PARTIELLEMENT_RECUE);
        }
        controler(reception, StatutReception.VALIDEE, validateur);
        return reception;
    }

    @Transactional
    public Reception rejeter(Long id, String motif, String username) {
        Reception reception = verrouiller(id);
        Utilisateur validateur = verifierControle(reception, username);
        if (motif == null || motif.isBlank()) {
            throw new RegleMetierException("Indiquez le motif du rejet pour que l'auteur puisse corriger.");
        }
        reception.setMotifRejet(motif.trim());
        controler(reception, StatutReception.REJETEE, validateur);
        return reception;
    }

    // ===================== Regles =====================

    /** Verrouille la commande AVANT de charger la reception : statuts et quantites lus sont a jour. */
    private Reception verrouiller(Long id) {
        Long commandeId = receptionRepository.findCommandeId(id)
                .orElseThrow(() -> new ElementIntrouvableException("Réception", id));
        commandeRepository.findPourMiseAJour(commandeId);
        return trouverAvecDetails(id);
    }

    private static void controler(Reception reception, StatutReception statut, Utilisateur validateur) {
        reception.setStatut(statut);
        reception.setValidePar(validateur);
        reception.setDateValidation(LocalDateTime.now());
    }

    private void verifierReceptionnable(CommandeAchat commande) {
        if (!commande.getStatut().estEnAttente()) {
            throw new RegleMetierException("La commande " + commande.getNumero() + " est "
                    + commande.getStatut().getLibelle().toLowerCase() + " : aucune réception possible.");
        }
        if (aUneReceptionEnAttente(commande.getId())) {
            throw new RegleMetierException("Une réception de cette commande attend déjà une validation ou une correction.");
        }
    }

    private static void verifierAuteur(Reception reception, Utilisateur utilisateur, String action) {
        if (!reception.isModifiable()) {
            throw new RegleMetierException("La réception " + reception.getNumero()
                    + " est validée, le stock a été mis à jour : impossible de la " + action + ".");
        }
        if (!reception.getSaisiPar().getId().equals(utilisateur.getId())) {
            throw new RegleMetierException("Seul l'auteur de la saisie (" + reception.getSaisiPar().getNomComplet()
                    + ") peut la " + action + ".");
        }
    }

    /** Principe des 4 yeux : le controleur doit etre different de l'auteur de la saisie. */
    private Utilisateur verifierControle(Reception reception, String username) {
        if (reception.getStatut() != StatutReception.A_VALIDER) {
            throw new RegleMetierException("Cette réception est " + reception.getStatut().getLibelle().toLowerCase()
                    + " : elle ne peut pas être contrôlée.");
        }
        return utilisateurConnecte.controleur(username, "Vous ne pouvez pas valider ou rejeter votre propre saisie : "
                + "elle doit être contrôlée par une autre personne.", reception.getSaisiPar());
    }

    private void appliquerLignes(ReceptionForm form, CommandeAchat commande, Reception reception) {
        Map<Long, LigneCommandeAchat> lignesCommande = commande.getLignes().stream()
                .collect(Collectors.toMap(LigneCommandeAchat::getId, Function.identity()));
        Map<Long, LigneReception> existantes = parLigneCommande(reception);
        Set<Long> dejaVues = new HashSet<>();

        for (int i = 0; i < form.getLignes().size(); i++) {
            LigneReceptionForm saisie = form.getLignes().get(i);
            LigneCommandeAchat lc = lignesCommande.get(saisie.getLigneCommandeId());
            if (lc == null || !dejaVues.add(lc.getId())) {
                throw new RegleMetierException("Ligne de commande inconnue ou en double. Rechargez la page.");
            }
            String champ = "lignes[" + i + "]";
            if (saisie.getQuantiteRecue().compareTo(lc.getQuantiteRestante()) > 0) {
                throw new RegleMetierException(champ + ".quantiteRecue",
                        "Maximum " + Nombres.sansZeros(lc.getQuantiteRestante()) + " (reste à recevoir)");
            }
            verifierEntier(lc, saisie.getQuantiteRecue(), champ + ".quantiteRecue");
            verifierEntier(lc, saisie.getQuantiteRefusee(), champ + ".quantiteRefusee");

            if (saisie.getQuantiteRecue().signum() == 0 && saisie.getQuantiteRefusee().signum() == 0) {
                continue; // rien n'est arrive : la ligne est retiree plus bas si elle existait
            }
            LigneReception ligne = existantes.remove(lc.getId());
            if (ligne == null) {
                ligne = new LigneReception();
                ligne.setLigneCommande(lc);
                reception.ajouterLigne(ligne);
            }
            ligne.setQuantiteRecue(saisie.getQuantiteRecue());
            ligne.setQuantiteRefusee(saisie.getQuantiteRefusee());
            ligne.setCommentaire(texte(saisie.getCommentaire()));
        }
        reception.getLignes().removeAll(existantes.values());

        if (reception.getLignes().isEmpty()) {
            throw new RegleMetierException("Saisissez au moins une quantité reçue ou refusée.");
        }
    }

    /** Un article conditionne se recoit par paquets entiers (un paquet incomplet est refuse en entier). */
    private static void verifierEntier(LigneCommandeAchat lc, BigDecimal quantite, String champ) {
        if (lc.isConditionnee() && quantite.stripTrailingZeros().scale() > 0) {
            throw new RegleMetierException(champ, "Nombre entier de "
                    + lc.getUniteCommande().getLibelle().toLowerCase() + "s uniquement");
        }
    }

    private static Map<Long, LigneReception> parLigneCommande(Reception reception) {
        return reception.getLignes().stream()
                .collect(Collectors.toMap(l -> l.getLigneCommande().getId(), Function.identity()));
    }

    private static String texte(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
