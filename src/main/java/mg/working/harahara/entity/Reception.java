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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Bon de reception (BR) : un arrivage d'une commande d'achat, controle par une autre personne. */
@Entity
@Table(name = "reception")
@Getter
@Setter
@NoArgsConstructor
public class Reception {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20, updatable = false)
    private String numero;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "commande_id", updatable = false)
    private CommandeAchat commande;

    /** Ou la marchandise est rangee. */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "entrepot_id")
    private Entrepot entrepot;

    @Column(name = "date_reception", nullable = false)
    private LocalDate dateReception;

    @Column(name = "statut_id", nullable = false)
    private StatutReception statut = StatutReception.A_VALIDER;

    @Column(columnDefinition = "TEXT")
    private String observations;

    @Column(name = "motif_rejet", columnDefinition = "TEXT")
    private String motifRejet;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "saisi_par_id", updatable = false)
    private Utilisateur saisiPar;

    @Column(name = "date_saisie", nullable = false)
    private LocalDateTime dateSaisie = LocalDateTime.now();

    /** Controleur : celui qui a valide ou rejete. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "valide_par_id")
    private Utilisateur validePar;

    @Column(name = "date_validation")
    private LocalDateTime dateValidation;

    @Version
    private Long version;

    @OneToMany(mappedBy = "reception", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<LigneReception> lignes = new ArrayList<>();

    public void ajouterLigne(LigneReception ligne) {
        ligne.setReception(this);
        lignes.add(ligne);
    }

    /** Valeur HT des marchandises recues en bon etat, en Ariary. */
    public BigDecimal getValeurRecue() {
        return lignes.stream().map(LigneReception::getValeurRecue).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Modifiable / supprimable tant qu'elle n'a pas ete validee. */
    public boolean isModifiable() {
        return statut != StatutReception.VALIDEE;
    }
}
