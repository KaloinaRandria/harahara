package mg.working.harahara.repository;

import mg.working.harahara.dto.DetteCommande;
import mg.working.harahara.entity.CommandeAchat;
import mg.working.harahara.entity.Fournisseur;
import mg.working.harahara.entity.SoldeFournisseur;
import mg.working.harahara.entity.StatutCommande;
import mg.working.harahara.service.PaiementFournisseurService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Le SQL des dettes (listes, fiche fournisseur, tableau de bord, plafond) donne le meme resultat que
 * SoldeFournisseur (fiche commande), commande par commande. Necessite PostgreSQL, comme contextLoads.
 */
@SpringBootTest
@Transactional
class DetteFournisseurRepositoryTest {

    @Autowired
    private DetteFournisseurRepository detteRepository;
    @Autowired
    private FournisseurRepository fournisseurRepository;
    @Autowired
    private CommandeAchatRepository commandeRepository;
    @Autowired
    private PaiementFournisseurService paiementService;

    @Test
    void memeSoldeQueLaFicheCommande() {
        LocalDate jour = LocalDate.now();
        for (Fournisseur f : fournisseurRepository.findAll()) {
            Map<Long, DetteCommande> sql = detteRepository.commandesNonSoldees(f.getId(), jour).stream()
                    .collect(Collectors.toMap(DetteCommande::commandeId, Function.identity()));
            BigDecimal total = BigDecimal.ZERO;
            List<CommandeAchat> commandes = commandeRepository.findAll().stream()
                    .filter(c -> c.getFournisseur().getId().equals(f.getId()) && c.getStatut() != StatutCommande.ANNULEE)
                    .toList();
            for (CommandeAchat c : commandes) {
                SoldeFournisseur s = paiementService.solde(c);
                DetteCommande d = sql.get(c.getId());
                if (s.getResteAPayer().signum() == 0) {
                    assertEquals(null, d, c.getNumero() + " soldee mais listee");
                    continue;
                }
                assertEquals(0, s.getResteAPayer().compareTo(d.reste()), c.getNumero() + " reste");
                assertEquals(0, s.getMontantEnRetard().compareTo(d.retard()), c.getNumero() + " retard");
                assertEquals(0, s.getDu().compareTo(d.du()), c.getNumero() + " du");
                assertEquals(s.getProchaineEcheance(), d.echeance(), c.getNumero() + " echeance");
                total = total.add(s.getResteAPayer());
            }
            assertEquals(0, total.compareTo(detteRepository.resteFournisseur(f.getId(), jour)), f.getNom() + " total");
        }
    }
}
