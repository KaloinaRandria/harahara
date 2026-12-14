package mg.working.harahara.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Trace d'un changement de prix de vente (a la piece ou au conditionnement). */
@Entity
@Table(name = "historique_prix_vente")
@Getter
@Setter
@NoArgsConstructor
public class HistoriquePrixVente {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id", updatable = false)
    private Article article;

    /** Unite du prix modifie : unite de stock ou conditionnement. */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "unite_id", updatable = false)
    private Unite unite;

    @Column(name = "ancien_prix", precision = 18, scale = 2, updatable = false)
    private BigDecimal ancienPrix;

    @Column(name = "nouveau_prix", precision = 18, scale = 2, updatable = false)
    private BigDecimal nouveauPrix;

    /** CMUP de l'unite de stock au moment du changement (null si jamais en stock). */
    @Column(precision = 18, scale = 4, updatable = false)
    private BigDecimal cmup;

    @Column(length = 255, updatable = false)
    private String motif;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "utilisateur_id", updatable = false)
    private Utilisateur utilisateur;

    @Column(name = "date_changement", nullable = false, updatable = false)
    private LocalDateTime dateChangement = LocalDateTime.now();
}
