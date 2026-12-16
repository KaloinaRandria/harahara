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

/** Vente a un client. Une fois VALIDEE, c'est une facture : elle ne change plus. */
@Entity
@Table(name = "vente")
@Getter
@Setter
@NoArgsConstructor
public class Vente {

    private static final BigDecimal CENT = BigDecimal.valueOf(100);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Numero de facture FV-AAAA-NNNN, attribue a la validation uniquement. */
    @Column(unique = true, length = 20)
    private String numero;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_id")
    private Client client;

    /** D'ou sortent les articles : un seul entrepot par vente. */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "entrepot_id")
    private Entrepot entrepot;

    @Column(name = "date_vente", nullable = false)
    private LocalDate dateVente = LocalDate.now();

    @Column(name = "statut_id", nullable = false)
    private StatutVente statut = StatutVente.BROUILLON;

    /** Taux de TVA applique (copie du parametre au moment de la saisie). */
    @Column(name = "taux_tva", nullable = false, precision = 5, scale = 2)
    private BigDecimal tauxTva;

    @Column(name = "total_brut_ht", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalBrutHt = BigDecimal.ZERO;

    @Column(name = "total_remise", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalRemise = BigDecimal.ZERO;

    @Column(name = "total_ht", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalHt = BigDecimal.ZERO;

    @Column(name = "total_tva", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalTva = BigDecimal.ZERO;

    @Column(name = "total_ttc", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalTtc = BigDecimal.ZERO;

    /** Cout des articles vendus au CMUP, fige a la validation. */
    @Column(name = "cout_total", precision = 18, scale = 2)
    private BigDecimal coutTotal;

    @Column(name = "marge_totale", precision = 18, scale = 2)
    private BigDecimal margeTotale;

    /** Cumul des paiements non annules (mis a jour avec chaque paiement, facture verrouillee). */
    @Column(name = "montant_paye", nullable = false, precision = 18, scale = 2)
    private BigDecimal montantPaye = BigDecimal.ZERO;

    /** Cumul des remboursements non annules (trop-percu rendu au client, facture verrouillee). */
    @Column(name = "montant_rembourse", nullable = false, precision = 18, scale = 2)
    private BigDecimal montantRembourse = BigDecimal.ZERO;

    /** Cumul TTC des avoirs emis sur la facture. */
    @Column(name = "montant_avoirs", nullable = false, precision = 18, scale = 2)
    private BigDecimal montantAvoirs = BigDecimal.ZERO;

    @Column(columnDefinition = "TEXT")
    private String observations;

    @Column(name = "motif_controle", columnDefinition = "TEXT")
    private String motifControle;

    @Column(name = "commentaire_controle", columnDefinition = "TEXT")
    private String commentaireControle;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vendeur_id", updatable = false)
    private Utilisateur vendeur;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "controleur_id")
    private Utilisateur controleur;

    @Column(name = "date_creation", nullable = false, insertable = false, updatable = false)
    private LocalDateTime dateCreation;

    @Column(name = "date_controle")
    private LocalDateTime dateControle;

    @Column(name = "date_validation")
    private LocalDateTime dateValidation;

    @Version
    private Long version;

    @OneToMany(mappedBy = "vente", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<LigneVente> lignes = new ArrayList<>();

    public void ajouterLigne(LigneVente ligne) {
        ligne.setVente(this);
        lignes.add(ligne);
    }

    /**
     * Totaux de la facture. La TVA est calculee une seule fois sur le total HT,
     * puis arrondie a l'Ariary (pas d'ecarts d'arrondi ligne par ligne).
     */
    public void recalculerTotaux() {
        totalBrutHt = lignes.stream().map(LigneVente::getMontantBrutHt)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP);
        totalHt = lignes.stream().map(LigneVente::getMontantHt)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP);
        totalRemise = totalBrutHt.subtract(totalHt).max(BigDecimal.ZERO);
        totalTva = totalHt.multiply(tauxTva).divide(CENT, 0, RoundingMode.HALF_UP);
        totalTtc = totalHt.add(totalTva);
    }

    /** Cout et marge figes a la validation (CMUP du moment, en unites de stock). */
    public void figerMarge() {
        coutTotal = lignes.stream().map(LigneVente::getCout)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP);
        margeTotale = totalHt.subtract(coutTotal);
    }

    /** Marge en % du chiffre d'affaires HT (taux de marque). */
    public BigDecimal getTauxMarque() {
        if (margeTotale == null || totalHt.signum() == 0) {
            return null;
        }
        return margeTotale.multiply(CENT).divide(totalHt, 1, RoundingMode.HALF_UP);
    }

    /** Taux de TVA de CETTE vente superieur a 0. */
    public boolean isTvaApplicable() {
        return tauxTva != null && tauxTva.signum() > 0;
    }

    public boolean isModifiable() {
        return statut == StatutVente.BROUILLON;
    }

    /** Montant TTC du apres avoirs. */
    public BigDecimal getNetAPayer() {
        return totalTtc.subtract(montantAvoirs).max(BigDecimal.ZERO);
    }

    /** Argent reellement garde : paiements moins remboursements. */
    public BigDecimal getEncaisseNet() {
        return montantPaye.subtract(montantRembourse);
    }

    public BigDecimal getResteAPayer() {
        return getNetAPayer().subtract(getEncaisseNet()).max(BigDecimal.ZERO);
    }

    /** Client au comptant (plafond de credit a 0) qui n'a pas tout paye : simple alerte, rien n'est bloque. */
    public boolean isComptantImpaye() {
        return statut == StatutVente.VALIDEE && !client.isCreditAutorise() && getResteAPayer().signum() > 0;
    }

    /** Trop-percu a rembourser au client (paye plus que le net, apres un avoir). */
    public BigDecimal getTropPercu() {
        return getEncaisseNet().subtract(getNetAPayer()).max(BigDecimal.ZERO);
    }

    /** Etat d'encaissement, calcule (n'a de sens que pour une facture validee). */
    public StatutPaiement getStatutPaiement() {
        // le reste du est teste d'abord : un paiement annule apres remboursement le rend positif,
        // meme si la facture est entierement creditee
        if (getResteAPayer().signum() == 0) {
            return getNetAPayer().signum() == 0 && montantAvoirs.signum() > 0
                    ? StatutPaiement.SOLDEE_PAR_AVOIR : StatutPaiement.PAYEE;
        }
        return getEncaisseNet().signum() > 0 ? StatutPaiement.PARTIELLE : StatutPaiement.NON_PAYEE;
    }

    /** Facture validee dont il reste au moins une quantite a crediter. */
    public boolean isCreditable() {
        return statut == StatutVente.VALIDEE
                && lignes.stream().anyMatch(l -> l.getQuantiteCreditable().signum() > 0);
    }

    /** Libelle court : numero de facture, « Brouillon n° id », ou « Vente n° id » en attente de controle. */
    public String getLibelle() {
        if (numero != null) {
            return numero;
        }
        return (statut == StatutVente.BROUILLON ? "Brouillon n° " : "Vente n° ") + id;
    }
}
