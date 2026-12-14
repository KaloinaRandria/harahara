package mg.working.harahara.service;

import lombok.RequiredArgsConstructor;
import mg.working.harahara.entity.Utilisateur;
import mg.working.harahara.exception.RegleMetierException;
import mg.working.harahara.repository.UtilisateurRepository;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * Utilisateur connecte vu par les services metier, et principe des 4 yeux (maker / checker)
 * commun aux receptions, ventes et inventaires. Le test de statut du document reste dans
 * chaque service ; ici, uniquement la regle « le controleur est une autre personne ».
 */
@Service
@RequiredArgsConstructor
public class UtilisateurConnecteService {

    private final UtilisateurRepository utilisateurRepository;

    /** Utilisateur connecte, par son identifiant de connexion. */
    public Utilisateur trouver(String username) {
        return utilisateurRepository.findByUsernameIgnoreCase(username)
                .orElseThrow(() -> new RegleMetierException("Utilisateur connecté introuvable"));
    }

    /**
     * Principe des 4 yeux : renvoie le controleur connecte s'il n'est aucun des intervenants
     * du document (saisisseur, compteur...), sinon leve une {@link RegleMetierException}
     * avec le message fourni. Les intervenants {@code null} sont ignores.
     */
    public Utilisateur controleur(String username, String messageSiIntervenant, Utilisateur... intervenants) {
        Utilisateur controleur = trouver(username);
        for (Utilisateur intervenant : intervenants) {
            if (intervenant != null && Objects.equals(intervenant.getId(), controleur.getId())) {
                throw new RegleMetierException(messageSiIntervenant);
            }
        }
        return controleur;
    }
}
