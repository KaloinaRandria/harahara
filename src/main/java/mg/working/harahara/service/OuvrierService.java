package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Ouvrier;
import mg.working.harahara.exception.DoublonException;
import mg.working.harahara.exception.ElementIntrouvableException;
import mg.working.harahara.repository.OuvrierRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OuvrierService {

    private final OuvrierRepository ouvrierRepository;

    /** @param actif null = tous, true = actifs, false = inactifs */
    public Page<Ouvrier> rechercher(String texte, Boolean actif, Pageable pageable) {
        return ouvrierRepository.rechercher(texte == null ? "" : texte.trim(), actif, pageable);
    }

    public Ouvrier trouver(Long id) {
        return ouvrierRepository.findById(id)
                .orElseThrow(() -> new ElementIntrouvableException("Ouvrier", id));
    }

    public List<Ouvrier> listerActifs() {
        return ouvrierRepository.findByActifTrueOrderByNomAsc();
    }

    @Transactional
    public Ouvrier enregistrer(Ouvrier saisie) {
        String nom = saisie.getNom().trim();
        ouvrierRepository.findByNomIgnoreCase(nom)
                .filter(existant -> !existant.getId().equals(saisie.getId()))
                .ifPresent(existant -> {
                    throw new DoublonException("nom", "Un ouvrier nommé « " + nom + " » existe déjà");
                });
        Ouvrier ouvrier = saisie.getId() == null ? new Ouvrier() : trouver(saisie.getId());
        ouvrier.setNom(nom);
        ouvrier.setTelephone(texte(saisie.getTelephone()));
        return ouvrierRepository.save(ouvrier);
    }

    /** Desactive / reactive : un ouvrier n'est jamais supprime (il reste sur ses ordres de fabrication). */
    @Transactional
    public Ouvrier basculerActif(Long id) {
        Ouvrier ouvrier = trouver(id);
        ouvrier.setActif(!ouvrier.isActif());
        return ouvrier;
    }

    private static String texte(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
