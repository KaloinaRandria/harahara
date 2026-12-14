package mg.working.harahara.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Article du catalogue, partage par les achats, le stock, la fabrication et les ventes.
 * L'unite de stock est aussi l'unite de vente. Un conditionnement d'achat facultatif
 * (ex. paquet de 100 pieces) oblige a acheter l'article par paquets entiers.
 */
@Entity
@Table(name = "article")
@Getter
@Setter
@NoArgsConstructor
public class Article {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Generee automatiquement a la creation (ART-0001) par ArticleService, jamais saisie. */
    @Column(nullable = false, unique = true, length = 50, updatable = false)
    private String reference;

    @NotBlank(message = "La désignation est obligatoire")
    @Size(max = 200, message = "200 caractères maximum")
    @Column(nullable = false, length = 200)
    private String designation;

    @NotNull(message = "Le type est obligatoire")
    @Column(name = "type_article_id", nullable = false)
    private TypeArticle type;

    /** Unite de stock et de vente (ex. piece, kg). */
    @NotNull(message = "L'unité est obligatoire")
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "unite_id", nullable = false)
    private Unite unite;

    /** Unite d'achat imposee (ex. paquet) ; null = achat dans l'unite de stock. */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "unite_achat_id")
    private Unite uniteAchat;

    /** Nombre d'unites de stock dans une unite d'achat (ex. 100 pieces par paquet). */
    @DecimalMin(value = "1", inclusive = false, message = "Doit être supérieure à 1")
    @Digits(integer = 12, fraction = 3, message = "3 décimales maximum")
    @Column(name = "quantite_par_unite_achat", precision = 15, scale = 3)
    private BigDecimal quantiteParUniteAchat;

    @Size(max = 2000, message = "2000 caractères maximum")
    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false)
    private boolean actif = true;

    @Column(name = "date_creation", nullable = false, insertable = false, updatable = false)
    private LocalDateTime dateCreation;

    @Column(name = "date_modification")
    private LocalDateTime dateModification;

    @PreUpdate
    void avantMiseAJour() {
        dateModification = LocalDateTime.now();
    }

    /** L'article doit etre achete par conditionnement (paquet...). */
    public boolean isAchatParConditionnement() {
        return uniteAchat != null && uniteAchat.getId() != null;
    }

    /** Unite dans laquelle l'article est commande au fournisseur. */
    public Unite getUniteCommande() {
        return isAchatParConditionnement() ? uniteAchat : unite;
    }

    /** Nombre d'unites de stock par unite commandee (1 sans conditionnement). */
    public BigDecimal getContenanceAchat() {
        return isAchatParConditionnement() ? quantiteParUniteAchat : BigDecimal.ONE;
    }
}
