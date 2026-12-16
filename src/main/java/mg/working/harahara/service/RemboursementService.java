package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.ModePaiement;
import mg.working.harahara.entity.Remboursement;
import mg.working.harahara.entity.StatutVente;
import mg.working.harahara.entity.Vente;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.RemboursementRepository;
import mg.working.harahara.repository.VenteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Remboursement du trop-percu : une facture payee puis creditee par un avoir laisse de l'argent
 * a rendre au client. Le cumul « montant rembourse » est mis a jour dans la meme transaction,
 * facture verrouillee. Ni le stock ni la marge ne bougent : l'avoir les a deja corriges.
 * Reserve aux roles ADMIN / CHECKER, annulation a l'ADMIN (voir le controleur).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RemboursementService {

    private static final int LONGUEUR_REFERENCE = 100;
    private static final int LONGUEUR_MOTIF = 255;

    private final RemboursementRepository remboursementRepository;
    private final VenteRepository venteRepository;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final ReferentielService referentielService;

    public List<Remboursement> lister(Long venteId) {
        return remboursementRepository.findByVenteIdOrderByIdAsc(venteId);
    }

    /** Facture d'un remboursement (pour revenir a la bonne page, meme en cas d'erreur). */
    public Long venteDe(Long remboursementId) {
        return remboursementRepository.findVenteId(remboursementId)
                .orElseThrow(() -> new ElementIntrouvableException("Remboursement", remboursementId));
    }

    @Transactional
    public Remboursement enregistrer(Long venteId, LocalDate date, BigDecimal montant, Short modeId,
                                     String reference, String username) {
        Vente vente = venteRepository.findPourMiseAJour(venteId)
                .orElseThrow(() -> new ElementIntrouvableException("Vente", venteId));
        if (vente.getStatut() != StatutVente.VALIDEE || vente.getTropPercu().signum() == 0) {
            throw new RegleMetierException("Cette facture n'a pas de trop-perçu à rembourser.");
        }
        if (modeId == null) {
            throw new RegleMetierException("Choisissez le mode de remboursement.");
        }
        ModePaiement mode = referentielService.choisirModePaiement(modeId);
        BigDecimal m = montant == null ? BigDecimal.ZERO : montant.setScale(0, RoundingMode.HALF_UP);
        if (m.signum() <= 0) {
            throw new RegleMetierException("Le montant doit être supérieur à 0.");
        }
        if (m.compareTo(vente.getTropPercu()) > 0) {
            throw new RegleMetierException("Le montant dépasse le trop-perçu ("
                    + Montants.ariary(vente.getTropPercu()) + ").");
        }
        LocalDate jour = date == null ? LocalDate.now() : date;
        if (jour.isAfter(LocalDate.now())) {
            throw new RegleMetierException("La date de remboursement ne peut pas être dans le futur.");
        }
        if (jour.isBefore(vente.getDateVente())) {
            throw new RegleMetierException("La date de remboursement ne peut pas précéder la facture.");
        }
        String ref = reference == null || reference.isBlank() ? null : reference.trim();
        if (mode.isReferenceObligatoire() && ref == null) {
            throw new RegleMetierException("Indiquez la référence (n° de transaction, de chèque ou de virement) : "
                    + "elle permet de rapprocher le remboursement.");
        }
        if (ref != null && ref.length() > LONGUEUR_REFERENCE) {
            throw new RegleMetierException("La référence est limitée à " + LONGUEUR_REFERENCE + " caractères.");
        }

        Remboursement remboursement = new Remboursement();
        remboursement.setVente(vente);
        remboursement.setDateRemboursement(jour);
        remboursement.setMontant(m);
        remboursement.setMode(mode);
        remboursement.setReference(ref);
        remboursement.setSaisiPar(utilisateurConnecte.trouver(username));
        vente.setMontantRembourse(vente.getMontantRembourse().add(m));
        return remboursementRepository.save(remboursement);
    }

    /** Annulation tracee (erreur de saisie, virement rejete...). Le remboursement reste visible, barre. */
    @Transactional
    public Remboursement annuler(Long remboursementId, String motif, String username) {
        // verrou avant lecture : deux annulations simultanees ne corrigent pas le cumul deux fois
        Vente vente = venteRepository.findPourMiseAJour(venteDe(remboursementId)).orElseThrow();
        Remboursement remboursement = remboursementRepository.findById(remboursementId).orElseThrow();
        if (remboursement.isAnnule()) {
            throw new RegleMetierException("Ce remboursement est déjà annulé.");
        }
        if (motif == null || motif.isBlank()) {
            throw new RegleMetierException("Indiquez le motif de l'annulation.");
        }
        if (motif.trim().length() > LONGUEUR_MOTIF) {
            throw new RegleMetierException("Le motif est limité à " + LONGUEUR_MOTIF + " caractères.");
        }
        remboursement.setAnnule(true);
        remboursement.setMotifAnnulation(motif.trim());
        remboursement.setAnnulePar(utilisateurConnecte.trouver(username));
        remboursement.setDateAnnulation(LocalDateTime.now());
        vente.setMontantRembourse(vente.getMontantRembourse().subtract(remboursement.getMontant()));
        return remboursement;
    }
}
