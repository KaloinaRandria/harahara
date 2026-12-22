package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Fournisseur;
import mg.working.harahara.exception.DoublonException;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.repository.FournisseurRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FournisseurService {

    private final FournisseurRepository fournisseurRepository;

    /** @param actif null = tous, true = actifs, false = inactifs */
    public Page<Fournisseur> rechercher(String texte, Boolean actif, Pageable pageable) {
        return fournisseurRepository.rechercher(texte == null ? "" : texte.trim(), actif, pageable);
    }

    public Fournisseur trouver(Long id) {
        return fournisseurRepository.findById(id)
                .orElseThrow(() -> new ElementIntrouvableException("Fournisseur", id));
    }

    public List<Fournisseur> listerActifs() {
        return fournisseurRepository.findByActifTrueOrderByNomAsc();
    }

    @Transactional
    public Fournisseur enregistrer(Fournisseur saisie) {
        String nom = saisie.getNom().trim();

        fournisseurRepository.findByNomIgnoreCase(nom)
                .filter(existant -> !existant.getId().equals(saisie.getId()))
                .ifPresent(existant -> {
                    throw new DoublonException("nom", "Un fournisseur nommé « " + nom + " » existe déjà");
                });

        Fournisseur fournisseur = saisie.getId() == null ? new Fournisseur() : trouver(saisie.getId());
        fournisseur.setNom(nom);
        fournisseur.setContact(vide(saisie.getContact()));
        fournisseur.setTelephone(vide(saisie.getTelephone()));
        fournisseur.setEmail(vide(saisie.getEmail()));
        fournisseur.setAdresse(vide(saisie.getAdresse()));
        fournisseur.setNif(vide(saisie.getNif()));
        fournisseur.setStat(vide(saisie.getStat()));
        fournisseur.setDelaiPaiementJours(saisie.getDelaiPaiementJours());
        fournisseur.setPlafondCredit(saisie.getPlafondCredit());
        return fournisseurRepository.save(fournisseur);
    }

    /** Desactive / reactive : un fournisseur n'est jamais supprime (il reste sur ses commandes). */
    @Transactional
    public Fournisseur basculerActif(Long id) {
        Fournisseur fournisseur = trouver(id);
        fournisseur.setActif(!fournisseur.isActif());
        return fournisseur;
    }

    private static String vide(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
