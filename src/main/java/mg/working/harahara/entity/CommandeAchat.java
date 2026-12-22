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
import jakarta.persistence.PreUpdate;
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

/** Commande d'achat a un fournisseur local, montants en Ariary hors taxe. */
@Entity
@Table(name = "commande_achat")
@Getter
@Setter
@NoArgsConstructor
public class CommandeAchat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20, updatable = false)
    private String numero;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fournisseur_id")
    private Fournisseur fournisseur;

    @Column(name = "date_commande", nullable = false)
    private LocalDate dateCommande;

    @Column(name = "date_livraison_prevue", nullable = false)
    private LocalDate dateLivraisonPrevue;

    /** Total HT des lignes en Ariary (stocke pour les listes, recalcule a chaque enregistrement). */
    @Column(name = "montant_total", nullable = false, precision = 20, scale = 2)
    private BigDecimal montantTotal = BigDecimal.ZERO;

    /** Delai de paiement en jours apres chaque reception, recopie du fournisseur a la creation. */
    @Column(name = "delai_paiement_jours", nullable = false)
    private int delaiPaiementJours;

    /** Taux de TVA (%) fige a la creation : la dette ne bouge pas si le parametre global change. */
    @Column(name = "taux_tva", nullable = false, precision = 5, scale = 2)
    private BigDecimal tauxTva = BigDecimal.ZERO;

    /** Cumul des paiements fournisseur non annules (mis a jour commande verrouillee). */
    @Column(name = "montant_paye", nullable = false, precision = 18, scale = 2)
    private BigDecimal montantPaye = BigDecimal.ZERO;

    @Column(name = "statut_id", nullable = false)
    private StatutCommande statut = StatutCommande.BROUILLON;

    @Column(columnDefinition = "TEXT")
    private String observations;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cree_par_id", updatable = false)
    private Utilisateur creePar;

    @Column(name = "date_creation", nullable = false, insertable = false, updatable = false)
    private LocalDateTime dateCreation;

    @Column(name = "date_modification")
    private LocalDateTime dateModification;

    /** Verrouillage optimiste : empeche deux utilisateurs d'ecraser leurs modifications. */
    @Version
    private Long version;

    @OneToMany(mappedBy = "commande", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<LigneCommandeAchat> lignes = new ArrayList<>();

    @PreUpdate
    void avantMiseAJour() {
        dateModification = LocalDateTime.now();
    }

    public void ajouterLigne(LigneCommandeAchat ligne) {
        ligne.setCommande(this);
        lignes.add(ligne);
    }

    public void recalculerMontantTotal() {
        montantTotal = lignes.stream()
                .map(LigneCommandeAchat::getMontant)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** TVA sur le total HT au taux donne (en %), arrondie a l'Ariary pres. */
    public BigDecimal montantTva(BigDecimal tauxTva) {
        return montantTotal.multiply(tauxTva).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
    }

    /** TVA au taux fige sur la commande. */
    public BigDecimal getMontantTva() {
        return montantTva(tauxTva);
    }

    /** Total TTC commande, au taux fige : plafond des paiements tant que la marchandise est attendue. */
    public BigDecimal getMontantTtc() {
        return montantTotal.add(getMontantTva());
    }

    /** Peut recevoir un paiement : commandee, en cours de reception, recue ou cloturee. */
    public boolean isPayable() {
        return statut == StatutCommande.COMMANDEE || statut == StatutCommande.PARTIELLEMENT_RECUE
                || statut == StatutCommande.RECUE || statut == StatutCommande.CLOTUREE;
    }

    /** Date de livraison depassee alors que la marchandise est encore attendue. */
    public boolean isEnRetard() {
        return statut.estEnAttente() && dateLivraisonPrevue.isBefore(LocalDate.now());
    }

    /** Modifiable tant que rien n'a ete recu. */
    public boolean isModifiable() {
        return (statut == StatutCommande.BROUILLON || statut == StatutCommande.COMMANDEE) && !aDejaRecu();
    }

    public boolean aDejaRecu() {
        return lignes.stream().anyMatch(l -> l.getQuantiteRecue().signum() > 0);
    }
}
