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
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Transfert TR-AAAA-NNNN : deplace des articles d'un entrepot a un autre. Immediat et definitif ;
 * une erreur se corrige par un transfert en sens inverse. Ni la quantite totale ni le CMUP ne changent.
 */
@Entity
@Table(name = "transfert")
@Getter
@Setter
@NoArgsConstructor
public class Transfert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20, updatable = false)
    private String numero;

    @Column(name = "date_transfert", nullable = false, updatable = false)
    private LocalDate dateTransfert;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "source_id", updatable = false)
    private Entrepot source;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "destination_id", updatable = false)
    private Entrepot destination;

    @Column(columnDefinition = "TEXT", updatable = false)
    private String observations;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "saisi_par_id", updatable = false)
    private Utilisateur saisiPar;

    @Column(name = "date_creation", nullable = false, updatable = false)
    private LocalDateTime dateCreation = LocalDateTime.now();

    @OneToMany(mappedBy = "transfert", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<LigneTransfert> lignes = new ArrayList<>();

    public void ajouterLigne(LigneTransfert ligne) {
        ligne.setTransfert(this);
        lignes.add(ligne);
    }
}
