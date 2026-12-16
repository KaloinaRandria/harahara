package mg.working.harahara.service;

import mg.working.harahara.dto.AvoirForm;
import mg.working.harahara.entity.Article;
import mg.working.harahara.entity.Avoir;
import mg.working.harahara.entity.LigneVente;
import mg.working.harahara.entity.Role;
import mg.working.harahara.entity.StatutVente;
import mg.working.harahara.entity.Unite;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.entity.Vente;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.AvoirRepository;
import mg.working.harahara.repository.VenteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Avoirs successifs sur une facture dont les montants ne tombent pas juste (sans base de donnees). */
class AvoirServiceTest {

    private static final long VENTE = 1L;

    private final List<Avoir> emis = new ArrayList<>();
    private final Utilisateur vendeur = utilisateur(1L, "CHECKER");
    private final Utilisateur checker = utilisateur(2L, "CHECKER");
    private final Utilisateur admin = utilisateur(1L, "ADMIN");
    private Vente vente;
    private AvoirService service;

    /** 3 pieces a 333,50 : HT 1 001, TVA 20 % 200, TTC 1 201, cout 301. */
    @BeforeEach
    void preparer() {
        Unite piece = new Unite();
        piece.setLibelle("Pièce");
        Article article = new Article();
        article.setReference("ART-TEST");
        LigneVente ligne = new LigneVente();
        ligne.setId(10L);
        ligne.setArticle(article);
        ligne.setUniteVente(piece);
        ligne.appliquer(new BigDecimal("333.50"), null, BigDecimal.valueOf(3));
        ligne.setCoutUnitaire(new BigDecimal("100.40"));

        vente = new Vente();
        vente.setId(VENTE);
        vente.setStatut(StatutVente.VALIDEE);
        vente.setVendeur(vendeur);
        vente.setTauxTva(BigDecimal.valueOf(20));
        vente.getLignes().add(ligne);
        vente.setTotalHt(BigDecimal.valueOf(1001));
        vente.setTotalTva(BigDecimal.valueOf(200));
        vente.setTotalTtc(BigDecimal.valueOf(1201));
        vente.setCoutTotal(BigDecimal.valueOf(301));
        vente.setMontantPaye(BigDecimal.valueOf(1201));

        AvoirRepository avoirs = mock(AvoirRepository.class);
        when(avoirs.findByVenteIdOrderByIdAsc(VENTE)).thenAnswer(i -> List.copyOf(emis));
        when(avoirs.save(any(Avoir.class))).thenAnswer(i -> {
            emis.add(i.getArgument(0));
            return i.getArgument(0);
        });
        VenteRepository ventes = mock(VenteRepository.class);
        when(ventes.findPourMiseAJour(VENTE)).thenReturn(Optional.of(vente));
        VenteService venteService = mock(VenteService.class);
        when(venteService.trouverAvecDetails(VENTE)).thenReturn(vente);
        UtilisateurConnecteService connecte = mock(UtilisateurConnecteService.class);
        when(connecte.trouver("vendeur")).thenReturn(vendeur);
        when(connecte.trouver("checker")).thenReturn(checker);
        when(connecte.trouver("admin")).thenReturn(admin);
        service = new AvoirService(avoirs, ventes, connecte, venteService,
                mock(EntrepotService.class), mock(StockService.class), mock(NumerotationService.class));
    }

    /** Chaque piece vaut 401 TTC arrondie ; le dernier avoir n'en credite que 399 pour tomber sur 1 201. */
    @Test
    void dernierAvoirAbsorbeLesArrondis() {
        verifier(crediter(1), 334, 67, 401, 100);
        verifier(crediter(1), 334, 67, 401, 100);
        verifier(crediter(1), 333, 66, 399, 101);

        assertEquals(0, vente.getTotalTtc().compareTo(vente.getMontantAvoirs()));
        assertEquals(0, vente.getResteAPayer().signum());
        assertEquals(0, BigDecimal.valueOf(1201).compareTo(vente.getTropPercu()));
    }

    @Test
    void jamaisPlusQueLaQuantiteFacturee() {
        crediter(2);
        assertThrows(RegleMetierException.class, () -> crediter(2));
    }

    @Test
    void leVendeurNeCreditePasSaVenteSaufAdmin() {
        assertThrows(RegleMetierException.class, () -> service.creer(VENTE, saisie(1), "vendeur"));
        assertEquals(0, emis.size());
        service.creer(VENTE, saisie(1), "admin");
        assertEquals(1, emis.size());
    }

    private Avoir crediter(long quantite) {
        return service.creer(VENTE, saisie(quantite), "checker");
    }

    private static AvoirForm saisie(long quantite) {
        AvoirForm.Ligne ligne = new AvoirForm.Ligne(10L);
        ligne.setQuantite(BigDecimal.valueOf(quantite));
        ligne.setRetourStock(false);
        AvoirForm form = new AvoirForm();
        form.setMotif("Test");
        form.getLignes().add(ligne);
        return form;
    }

    private static void verifier(Avoir avoir, long ht, long tva, long ttc, long cout) {
        assertEquals(0, BigDecimal.valueOf(ht).compareTo(avoir.getTotalHt()), "HT " + avoir.getTotalHt());
        assertEquals(0, BigDecimal.valueOf(tva).compareTo(avoir.getTotalTva()), "TVA " + avoir.getTotalTva());
        assertEquals(0, BigDecimal.valueOf(ttc).compareTo(avoir.getTotalTtc()), "TTC " + avoir.getTotalTtc());
        assertEquals(0, BigDecimal.valueOf(cout).compareTo(avoir.getCoutTotal()), "cout " + avoir.getCoutTotal());
    }

    private static Utilisateur utilisateur(Long id, String codeRole) {
        Role role = new Role();
        role.setCode(codeRole);
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.getRoles().add(role);
        return u;
    }
}
