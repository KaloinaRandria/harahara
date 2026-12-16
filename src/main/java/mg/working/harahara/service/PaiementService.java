package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.ModePaiement;
import mg.working.harahara.entity.Paiement;
import mg.working.harahara.entity.StatutVente;
import mg.working.harahara.entity.Vente;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.PaiementRepository;
import mg.working.harahara.repository.VenteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Encaissements des factures. Le cumul « montant paye » de la facture est mis a jour
 * dans la meme transaction, facture verrouillee (deux encaissements simultanes ne
 * peuvent pas depasser le reste a payer).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaiementService {

    private static final int LONGUEUR_REFERENCE = 100;
    private static final int LONGUEUR_MOTIF = 255;

    private final PaiementRepository paiementRepository;
    private final VenteRepository venteRepository;
    private final UtilisateurConnecteService utilisateurConnecte;
    private final ReferentielService referentielService;

    public List<Paiement> lister(Long venteId) {
        return paiementRepository.findByVenteIdOrderByIdAsc(venteId);
    }

    public Paiement trouver(Long paiementId) {
        return paiementRepository.findById(paiementId)
                .orElseThrow(() -> new ElementIntrouvableException("Paiement", paiementId));
    }

    /** Facture d'un paiement (pour revenir a la bonne page, meme en cas d'erreur). */
    public Long venteDe(Long paiementId) {
        return paiementRepository.findVenteId(paiementId)
                .orElseThrow(() -> new ElementIntrouvableException("Paiement", paiementId));
    }

    @Transactional
    public Paiement enregistrer(Long venteId, LocalDate date, BigDecimal montant, Short modeId,
                                String reference, String username) {
        Vente vente = venteRepository.findPourMiseAJour(venteId)
                .orElseThrow(() -> new ElementIntrouvableException("Vente", venteId));
        if (vente.getStatut() != StatutVente.VALIDEE) {
            throw new RegleMetierException("Seule une facture validée peut être encaissée.");
        }
        if (modeId == null) {
            throw new RegleMetierException("Choisissez le mode de paiement.");
        }
        ModePaiement mode = referentielService.choisirModePaiement(modeId);
        if (montant == null || montant.signum() <= 0) {
            throw new RegleMetierException("Le montant doit être supérieur à 0.");
        }
        BigDecimal m = montant.setScale(0, RoundingMode.HALF_UP);
        if (m.compareTo(vente.getResteAPayer()) > 0) {
            throw new RegleMetierException("Le montant dépasse le reste à payer ("
                    + Montants.ariary(vente.getResteAPayer()) + ").");
        }
        LocalDate jour = date == null ? LocalDate.now() : date;
        if (jour.isAfter(LocalDate.now())) {
            throw new RegleMetierException("La date de paiement ne peut pas être dans le futur.");
        }
        if (jour.isBefore(vente.getDateVente())) {
            throw new RegleMetierException("La date de paiement ne peut pas précéder la facture.");
        }
        String ref = reference == null || reference.isBlank() ? null : reference.trim();
        if (mode.isReferenceObligatoire() && ref == null) {
            throw new RegleMetierException("Indiquez la référence (n° de transaction, de chèque ou de virement) : "
                    + "elle permet de rapprocher le paiement.");
        }
        if (ref != null && ref.length() > LONGUEUR_REFERENCE) {
            throw new RegleMetierException("La référence est limitée à " + LONGUEUR_REFERENCE + " caractères.");
        }

        Paiement paiement = new Paiement();
        paiement.setVente(vente);
        paiement.setDatePaiement(jour);
        paiement.setMontant(m);
        paiement.setMode(mode);
        paiement.setReference(ref);
        paiement.setSaisiPar(utilisateurConnecte.trouver(username));
        vente.setMontantPaye(vente.getMontantPaye().add(m));
        return paiementRepository.save(paiement);
    }

    /** Annulation tracee (erreur de saisie, cheque rejete...). Le paiement reste visible, barre. */
    @Transactional
    public Paiement annuler(Long paiementId, String motif, String username) {
        // verrou avant lecture : deux annulations simultanees ne corrigent pas le cumul deux fois
        Vente vente = venteRepository.findPourMiseAJour(venteDe(paiementId)).orElseThrow();
        Paiement paiement = paiementRepository.findById(paiementId).orElseThrow();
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
        vente.setMontantPaye(vente.getMontantPaye().subtract(paiement.getMontant()));
        return paiement;
    }
}
