package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.dto.SyntheseEntrepot;
import mg.working.harahara.entity.Entrepot;
import mg.working.harahara.exception.DoublonException;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.EntrepotRepository;
import mg.working.harahara.repository.InventaireRepository;
import mg.working.harahara.repository.StockEntrepotRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Entrepots : nom unique, un seul principal (toujours actif), desactivation au lieu de suppression.
 * Un entrepot ne se desactive que vide et sans operation en attente.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EntrepotService {

    private final EntrepotRepository entrepotRepository;
    private final StockEntrepotRepository stockEntrepotRepository;
    private final InventaireRepository inventaireRepository;

    // ===================== Lecture =====================

    /** @param actif null = tous, true = actifs, false = inactifs */
    public Page<Entrepot> rechercher(String texte, Boolean actif, Pageable pageable) {
        return entrepotRepository.rechercher(texte == null ? "" : texte.trim(), actif, pageable);
    }

    public Entrepot trouver(Long id) {
        return entrepotRepository.findById(id).orElseThrow(() -> new ElementIntrouvableException("Entrepôt", id));
    }

    /** Entrepot propose par defaut dans les saisies. */
    public Entrepot principal() {
        return entrepotRepository.findByPrincipalTrue()
                .orElseThrow(() -> new RegleMetierException("Aucun entrepôt principal : choisissez-en un dans Stock > Entrepôts."));
    }

    public List<Entrepot> listerActifs() {
        return entrepotRepository.findByActifTrueOrderByPrincipalDescNomAsc();
    }

    /** Entrepots actifs + celui du document s'il a ete desactive depuis. */
    public List<Entrepot> pourSaisie(Entrepot actuel) {
        List<Entrepot> entrepots = new ArrayList<>(listerActifs());
        if (actuel != null && entrepots.stream().noneMatch(e -> e.getId().equals(actuel.getId()))) {
            entrepots.add(actuel);
        }
        return entrepots;
    }

    /** Nombre d'articles et valeur du stock, par identifiant d'entrepot ; un entrepot vide est absent. */
    public Map<Long, SyntheseEntrepot> syntheses() {
        Map<Long, SyntheseEntrepot> resultat = new HashMap<>();
        for (Object[] l : stockEntrepotRepository.syntheseParEntrepot()) {
            resultat.put((Long) l[0], new SyntheseEntrepot((Long) l[1], (BigDecimal) l[2]));
        }
        return resultat;
    }

    // ===================== Validation d'une valeur saisie =====================

    /** @param actuel entrepot deja sur le document : accepte meme s'il a ete desactive depuis */
    public Entrepot choisir(Long id, Entrepot actuel, String champ) {
        if (id == null) {
            throw new RegleMetierException(champ, "Choisissez un entrepôt");
        }
        if (actuel != null && actuel.getId().equals(id)) {
            return actuel;
        }
        Entrepot entrepot = entrepotRepository.findById(id)
                .orElseThrow(() -> new RegleMetierException(champ, "Entrepôt introuvable"));
        if (!entrepot.isActif()) {
            throw new RegleMetierException(champ, "Cet entrepôt est désactivé");
        }
        return entrepot;
    }

    // ===================== Ecriture =====================

    @Transactional
    public Entrepot enregistrer(Entrepot saisie) {
        String nom = saisie.getNom().trim();
        entrepotRepository.findByNomIgnoreCase(nom)
                .filter(existant -> !existant.getId().equals(saisie.getId()))
                .ifPresent(existant -> {
                    throw new DoublonException("nom", "Un entrepôt nommé « " + nom + " » existe déjà");
                });
        Entrepot entrepot = saisie.getId() == null ? new Entrepot() : trouver(saisie.getId());
        entrepot.setNom(nom);
        entrepot.setAdresse(texte(saisie.getAdresse()));
        return entrepotRepository.save(entrepot);
    }

    @Transactional
    public Entrepot definirPrincipal(Long id) {
        Entrepot entrepot = trouver(id);
        if (!entrepot.isActif()) {
            throw new RegleMetierException("Un entrepôt désactivé ne peut pas être le principal.");
        }
        if (!entrepot.isPrincipal()) {
            // l'ancien d'abord : la base n'accepte qu'un seul principal a la fois
            entrepotRepository.findByPrincipalTrue().ifPresent(ancien -> ancien.setPrincipal(false));
            entrepotRepository.flush();
            entrepot.setPrincipal(true);
        }
        return entrepot;
    }

    @Transactional
    public Entrepot basculerActif(Long id) {
        Entrepot entrepot = trouver(id);
        if (entrepot.isActif()) {
            verifierDesactivable(entrepot);
        }
        entrepot.setActif(!entrepot.isActif());
        return entrepot;
    }

    private void verifierDesactivable(Entrepot entrepot) {
        String debut = "« " + entrepot.getNom() + " » ne peut pas être désactivé : ";
        if (entrepot.isPrincipal()) {
            throw new RegleMetierException(debut + "c'est l'entrepôt principal. Choisissez-en un autre d'abord.");
        }
        if (stockEntrepotRepository.contientDuStock(entrepot.getId())) {
            throw new RegleMetierException(debut + "il contient encore du stock. Transférez-le vers un autre entrepôt.");
        }
        if (inventaireRepository.existsByEntrepotIdAndStatutIn(entrepot.getId(), InventaireRepository.OUVERTS)) {
            throw new RegleMetierException(debut + "un inventaire y est ouvert.");
        }
        if (entrepotRepository.compterOrdresEnCours(entrepot.getId()) > 0) {
            throw new RegleMetierException(debut + "des ordres de fabrication en cours doivent encore y ranger des articles.");
        }
        if (entrepotRepository.compterDocumentsAValider(entrepot.getId()) > 0) {
            throw new RegleMetierException(debut + "des réceptions, ventes ou remises de matières y attendent une validation.");
        }
    }

    private static String texte(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
