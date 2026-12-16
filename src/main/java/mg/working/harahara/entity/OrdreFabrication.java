package mg.working.harahara.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Ordre de fabrication (OF) : matieres remises a un ouvrier, puis produits finis rendus.
 * Chaque etape (remise, cloture) est saisie par une personne et controlee par une autre.
 */
@Entity
@Table(name = "ordre_fabrication")
@Getter
@Setter
@NoArgsConstructor
public class OrdreFabrication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20, updatable = false)
    private String numero;

    /** Produit fini a fabriquer. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id", updatable = false)
    private Article article;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ouvrier_id")
    private Ouvrier ouvrier;

    /** D'ou sortent les matieres, et ou reviennent celles qui ne sont pas utilisees. */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "entrepot_id")
    private Entrepot entrepot;

    @Column(name = "date_ordre", nullable = false)
    private LocalDate dateOrdre;

    @Column(name = "quantite_prevue", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantitePrevue;

    @Column(name = "statut_id", nullable = false)
    private StatutFabrication statut = StatutFabrication.BROUILLON;

    @Column(columnDefinition = "TEXT")
    private String observations;

    // ----- Remise des matieres -----

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cree_par_id", updatable = false)
    private Utilisateur creePar;

    @Column(name = "date_creation", nullable = false, updatable = false)
    private LocalDateTime dateCreation = LocalDateTime.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "remise_validee_par_id")
    private Utilisateur remiseValideePar;

    @Column(name = "date_remise")
    private LocalDateTime dateRemise;

    // ----- Retour de l'ouvrier et cloture -----

    /** Ou sont ranges les produits finis : choisi avec le retour de l'ouvrier. */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "entrepot_produit_id")
    private Entrepot entrepotProduit;

    /** Pieces conformes : elles seules entrent en stock. */
    @Column(name = "quantite_bonne", precision = 15, scale = 3)
    private BigDecimal quantiteBonne;

    /** Pieces ratees : leur cout est supporte par les pieces bonnes. */
    @Column(name = "quantite_ratee", precision = 15, scale = 3)
    private BigDecimal quantiteRatee;

    @Column(name = "main_oeuvre", precision = 18, scale = 2)
    private BigDecimal mainOeuvre;

    @Column(name = "observations_cloture", columnDefinition = "TEXT")
    private String observationsCloture;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cloture_saisie_par_id")
    private Utilisateur clotureSaisiePar;

    @Column(name = "date_saisie_cloture")
    private LocalDateTime dateSaisieCloture;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cloture_validee_par_id")
    private Utilisateur clotureValideePar;

    @Column(name = "date_cloture")
    private LocalDateTime dateCloture;

    /** Cout des matieres consommees, fige a la validation de la cloture. */
    @Column(name = "cout_matieres", precision = 18, scale = 2)
    private BigDecimal coutMatieres;

    /** Cout de revient d'une piece bonne, fige a la validation ; null si tout est rate. */
    @Column(name = "cout_revient_unitaire", precision = 18, scale = 4)
    private BigDecimal coutRevientUnitaire;

    // ----- Dernier refus (remise ou cloture) -----

    @Column(name = "motif_refus", columnDefinition = "TEXT")
    private String motifRefus;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "refuse_par_id")
    private Utilisateur refusePar;

    @Version
    private Long version;

    @OneToMany(mappedBy = "ordre", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<LigneOrdreFabrication> lignes = new ArrayList<>();

    public void ajouterLigne(LigneOrdreFabrication ligne) {
        ligne.setOrdre(this);
        lignes.add(ligne);
    }

    /** Le retour de l'ouvrier a ete saisi (les ecarts et les couts ont un sens). */
    public boolean isRetourSaisi() {
        return statut == StatutFabrication.CLOTURE_A_VALIDER || statut == StatutFabrication.TERMINE;
    }

    /** Pieces fabriquees, bonnes ou ratees : base de la consommation theorique. */
    public BigDecimal getQuantiteProduite() {
        return zero(quantiteBonne).add(zero(quantiteRatee));
    }

    /** Matieres consommees au CMUP fige a la sortie. */
    public BigDecimal getValeurConsommee() {
        return lignes.stream().map(LigneOrdreFabrication::getValeurConsommee).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal getCoutTotal() {
        return getValeurConsommee().add(zero(mainOeuvre));
    }

    /** Cout total / quantite bonne, 4 decimales comme le CMUP ; null sans piece bonne. */
    public BigDecimal calculerCoutRevient() {
        return zero(quantiteBonne).signum() == 0 ? null
                : getCoutTotal().divide(quantiteBonne, 4, RoundingMode.HALF_UP);
    }

    private static BigDecimal zero(BigDecimal valeur) {
        return valeur == null ? BigDecimal.ZERO : valeur;
    }
}
