package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.CommandeAchat;
import mg.working.harahara.entity.ModePaiement;
import mg.working.harahara.entity.PaiementFournisseur;
import mg.working.harahara.entity.SoldeFournisseur;
import mg.working.harahara.entity.StatutCommande;
import mg.working.harahara.entity.StatutReception;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.CommandeAchatRepository;
import mg.working.harahara.repository.PaiementFournisseurRepository;
import mg.working.harahara.repository.ReceptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Paiements aux fournisseurs (credit fournisseur, module 6). La dette nait de la marchandise recue
 * et validee ; un acompte est possible avant la reception, dans la limite du TTC commande.
 * Le cumul « montant paye » est mis a jour dans la meme transaction, commande verrouillee.
 * Saisie par ACHETEUR ou ADMIN, annulation par l'ADMIN (voir le controleur), sans maker / checker.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaiementFournisseurService {

    private static final int LONGUEUR_REFERENCE = 100;
    private static final int LONGUEUR_MOTIF = 255;

    private final PaiementFournisseurRepository paiementRepository;
    private final CommandeAchatRepository commandeRepository;
    private final ReceptionRepository receptionRepository;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final ReferentielService referentielService;

    public List<PaiementFournisseur> lister(Long commandeId) {
        return paiementRepository.findByCommandeIdOrderByIdAsc(commandeId);
    }

    /** Commande d'un paiement (pour revenir a la bonne page, meme en cas d'erreur). */
    public Long commandeDe(Long paiementId) {
        return paiementRepository.findCommandeId(paiementId)
                .orElseThrow(() -> new ElementIntrouvableException("Paiement fournisseur", paiementId));
    }

    /** Du, regle, reste, avance, echeances et retard de la commande, a la date du jour. */
    public SoldeFournisseur solde(CommandeAchat commande) {
        return solde(commande, LocalDate.now());
    }

    SoldeFournisseur solde(CommandeAchat commande, LocalDate aujourdhui) {
        List<SoldeFournisseur.Livraison> livraisons = receptionRepository
                .montantsRecus(commande.getId(), StatutReception.VALIDEE).stream()
                .map(r -> new SoldeFournisseur.Livraison((LocalDate) r[0], (BigDecimal) r[1]))
                .toList();
        return SoldeFournisseur.calculer(livraisons, commande.getTauxTva(), commande.getDelaiPaiementJours(),
                commande.getMontantPaye(), aujourdhui);
    }

    /**
     * Plafond d'un paiement : tant que de la marchandise est attendue, le TTC commande moins le deja paye
     * (acompte autorise) ; une fois la commande recue ou cloturee, le reste a payer.
     */
    public BigDecimal plafond(CommandeAchat commande, SoldeFournisseur solde) {
        if (commande.getStatut() == StatutCommande.RECUE || commande.getStatut() == StatutCommande.CLOTUREE) {
            return solde.getResteAPayer();
        }
        return commande.getMontantTtc().subtract(commande.getMontantPaye()).max(BigDecimal.ZERO);
    }

    @Transactional
    public PaiementFournisseur enregistrer(Long commandeId, LocalDate date, BigDecimal montant, Short modeId,
                                           String reference, String username) {
        commandeRepository.findPourMiseAJour(commandeId)
                .orElseThrow(() -> new ElementIntrouvableException("Commande", commandeId));
        CommandeAchat commande = commandeRepository.findAvecDetails(commandeId).orElseThrow();
        if (!commande.isPayable()) {
            throw new RegleMetierException("La commande " + commande.getNumero() + " est "
                    + commande.getStatut().getLibelle().toLowerCase() + " : elle ne peut pas recevoir de paiement.");
        }
        if (modeId == null) {
            throw new RegleMetierException("Choisissez le mode de paiement.");
        }
        ModePaiement mode = referentielService.choisirModePaiement(modeId);
        BigDecimal m = montant == null ? BigDecimal.ZERO : montant.setScale(0, RoundingMode.HALF_UP);
        if (m.signum() <= 0) {
            throw new RegleMetierException("Le montant doit être supérieur à 0.");
        }
        BigDecimal plafond = plafond(commande, solde(commande));
        if (m.compareTo(plafond) > 0) {
            throw new RegleMetierException(plafond.signum() == 0
                    ? "Il ne reste rien à payer sur cette commande."
                    : "Le montant dépasse ce qui peut être payé sur cette commande (" + Montants.ariary(plafond) + ").");
        }
        LocalDate jour = date == null ? LocalDate.now() : date;
        if (jour.isAfter(LocalDate.now())) {
            throw new RegleMetierException("La date de paiement ne peut pas être dans le futur.");
        }
        if (jour.isBefore(commande.getDateCommande())) {
            throw new RegleMetierException("La date de paiement ne peut pas précéder la commande.");
        }
        String ref = reference == null || reference.isBlank() ? null : reference.trim();
        if (mode.isReferenceObligatoire() && ref == null) {
            throw new RegleMetierException("Indiquez la référence (n° de transaction, de chèque ou de virement) : "
                    + "elle permet de rapprocher le paiement.");
        }
        if (ref != null && ref.length() > LONGUEUR_REFERENCE) {
            throw new RegleMetierException("La référence est limitée à " + LONGUEUR_REFERENCE + " caractères.");
        }

        PaiementFournisseur paiement = new PaiementFournisseur();
        paiement.setCommande(commande);
        paiement.setDatePaiement(jour);
        paiement.setMontant(m);
        paiement.setMode(mode);
        paiement.setReference(ref);
        paiement.setSaisiPar(utilisateurConnecte.trouver(username));
        commande.setMontantPaye(commande.getMontantPaye().add(m));
        return paiementRepository.save(paiement);
    }

    /** Annulation tracee (erreur de saisie, cheque rejete...). Le paiement reste visible, barre. */
    @Transactional
    public PaiementFournisseur annuler(Long paiementId, String motif, String username) {
        // verrou avant lecture : deux annulations simultanees ne corrigent pas le cumul deux fois
        CommandeAchat commande = commandeRepository.findPourMiseAJour(commandeDe(paiementId)).orElseThrow();
        PaiementFournisseur paiement = paiementRepository.findById(paiementId).orElseThrow();
        if (paiement.isAnnule()) {
            throw new RegleMetierException("Ce paiement est déjà annulé.");
        }
        if (motif == null || motif.isBlank()) {
            throw new RegleMetierException("Indiquez le motif de l'annulation.");
        }
        if (motif.trim().length() > LONGUEUR_MOTIF) {
            throw new RegleMetierException("Le motif est limité à " + LONGUEUR_MOTIF + " caractères.");
        }
        paiement.setAnnule(true);
        paiement.setMotifAnnulation(motif.trim());
        paiement.setAnnulePar(utilisateurConnecte.trouver(username));
        paiement.setDateAnnulation(LocalDateTime.now());
        commande.setMontantPaye(commande.getMontantPaye().subtract(paiement.getMontant()));
        return paiement;
    }
}
