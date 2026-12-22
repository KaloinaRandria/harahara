package mg.working.harahara.service;

import mg.working.harahara.entity.CommandeAchat;
import mg.working.harahara.entity.ModePaiement;
import mg.working.harahara.entity.PaiementFournisseur;
import mg.working.harahara.entity.StatutCommande;
import mg.working.harahara.entity.StatutReception;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.CommandeAchatRepository;
import mg.working.harahara.repository.PaiementFournisseurRepository;
import mg.working.harahara.repository.ReceptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Regles de saisie et d'annulation des paiements fournisseur (sans base de donnees). */
class PaiementFournisseurServiceTest {

    private static final long COMMANDE = 1L;
    private static final short ESPECES = 1;
    private static final short VIREMENT = 2;
    private static final LocalDate AUJOURDHUI = LocalDate.now();

    private final List<Object[]> receptions = new ArrayList<>();
    private CommandeAchat commande;
    private CommandeAchatRepository commandes;
    private PaiementFournisseurRepository paiements;
    private PaiementFournisseurService service;

    /** Commande de 1 000 000 Ar HT sans TVA, passee il y a 10 jours. */
    @BeforeEach
    void preparer() {
        commande = new CommandeAchat();
        commande.setId(COMMANDE);
        commande.setNumero("CA-TEST");
        commande.setStatut(StatutCommande.COMMANDEE);
        commande.setDateCommande(AUJOURDHUI.minusDays(10));
        commande.setMontantTotal(BigDecimal.valueOf(1_000_000));
        commande.setDelaiPaiementJours(30);

        commandes = mock(CommandeAchatRepository.class);
        when(commandes.findPourMiseAJour(COMMANDE)).thenReturn(Optional.of(commande));
        when(commandes.findAvecDetails(COMMANDE)).thenReturn(Optional.of(commande));
        paiements = mock(PaiementFournisseurRepository.class);
        when(paiements.save(any(PaiementFournisseur.class))).thenAnswer(i -> i.getArgument(0));
        ReceptionRepository receptionRepository = mock(ReceptionRepository.class);
        when(receptionRepository.montantsRecus(COMMANDE, StatutReception.VALIDEE)).thenAnswer(i -> receptions);
        UtilisateurConnecteService connecte = mock(UtilisateurConnecteService.class);
        when(connecte.trouver(any())).thenReturn(new Utilisateur());
        ReferentielService referentiels = mock(ReferentielService.class);
        when(referentiels.choisirModePaiement(ESPECES)).thenReturn(mode(false));
        when(referentiels.choisirModePaiement(VIREMENT)).thenReturn(mode(true));

        service = new PaiementFournisseurService(paiements, commandes, receptionRepository, connecte, referentiels);
    }

    @Test
    void acompteAvantReceptionDansLaLimiteDuTotal() {
        payer(300_000);
        payer(700_000);
        assertEquals(0, BigDecimal.valueOf(1_000_000).compareTo(commande.getMontantPaye()));
        assertThrows(RegleMetierException.class, () -> payer(1));
    }

    @Test
    void commandeRecueLimiteeAuResteAPayer() {
        recevoir(AUJOURDHUI.minusDays(2), 600_000);
        commande.setStatut(StatutCommande.CLOTUREE);
        commande.setMontantPaye(BigDecimal.valueOf(300_000));
        assertThrows(RegleMetierException.class, () -> payer(300_001));
        payer(300_000);
        assertEquals(0, BigDecimal.valueOf(600_000).compareTo(commande.getMontantPaye()));
    }

    @Test
    void brouillonOuAnnuleeRefusee() {
        commande.setStatut(StatutCommande.BROUILLON);
        assertThrows(RegleMetierException.class, () -> payer(1_000));
        commande.setStatut(StatutCommande.ANNULEE);
        assertThrows(RegleMetierException.class, () -> payer(1_000));
    }

    @Test
    void dateNiFutureNiAnterieureALaCommande() {
        assertThrows(RegleMetierException.class,
                () -> service.enregistrer(COMMANDE, AUJOURDHUI.plusDays(1), BigDecimal.TEN, ESPECES, "", "acheteur"));
        assertThrows(RegleMetierException.class,
                () -> service.enregistrer(COMMANDE, AUJOURDHUI.minusDays(11), BigDecimal.TEN, ESPECES, "", "acheteur"));
    }

    @Test
    void referenceExigeeSelonLeMode() {
        assertThrows(RegleMetierException.class,
                () -> service.enregistrer(COMMANDE, AUJOURDHUI, BigDecimal.TEN, VIREMENT, " ", "acheteur"));
        assertThrows(RegleMetierException.class,
                () -> service.enregistrer(COMMANDE, AUJOURDHUI, BigDecimal.TEN, VIREMENT, "x".repeat(101), "acheteur"));
        service.enregistrer(COMMANDE, AUJOURDHUI, BigDecimal.TEN, VIREMENT, "VIR-001", "acheteur");
    }

    /** Annulation : verrou de la commande avant lecture du paiement, cumul corrige une seule fois. */
    @Test
    void annulationVerrouilleDAbordEtUneSeuleFois() {
        PaiementFournisseur p = payer(400_000);
        p.setId(9L);
        when(paiements.findCommandeId(9L)).thenReturn(Optional.of(COMMANDE));
        when(paiements.findById(9L)).thenReturn(Optional.of(p));

        assertThrows(RegleMetierException.class, () -> service.annuler(9L, " ", "admin"));
        service.annuler(9L, "Chèque rejeté", "admin");
        assertTrue(p.isAnnule());
        assertEquals(0, commande.getMontantPaye().signum());
        assertThrows(RegleMetierException.class, () -> service.annuler(9L, "Encore", "admin"));
        assertEquals(0, commande.getMontantPaye().signum());

        InOrder ordre = inOrder(commandes, paiements);
        ordre.verify(commandes).findPourMiseAJour(COMMANDE);
        ordre.verify(paiements).findById(9L);
    }

    private PaiementFournisseur payer(long montant) {
        return service.enregistrer(COMMANDE, AUJOURDHUI, BigDecimal.valueOf(montant), ESPECES, "", "acheteur");
    }

    private void recevoir(LocalDate date, long ht) {
        receptions.add(new Object[]{date, BigDecimal.valueOf(ht)});
    }

    private static ModePaiement mode(boolean referenceObligatoire) {
        ModePaiement m = new ModePaiement();
        m.setReferenceObligatoire(referenceObligatoire);
        m.setLibelle(referenceObligatoire ? "Virement" : "Espèces");
        return m;
    }
}
