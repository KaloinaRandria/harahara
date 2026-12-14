package mg.working.harahara.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Fournisseur local (Madagascar) : tous les achats sont en Ariary. */
@Entity
@Table(name = "fournisseur")
@Getter
@Setter
@NoArgsConstructor
public class Fournisseur {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Le nom est obligatoire")
    @Size(max = 150, message = "150 caractères maximum")
    @Column(nullable = false, length = 150)
    private String nom;

    @Size(max = 150, message = "150 caractères maximum")
    @Column(length = 150)
    private String contact;

    @Size(max = 50, message = "50 caractères maximum")
    @Column(length = 50)
    private String telephone;

    @Email(message = "Adresse e-mail invalide")
    @Size(max = 150, message = "150 caractères maximum")
    @Column(length = 150)
    private String email;

    @Size(max = 255, message = "255 caractères maximum")
    @Column(length = 255)
    private String adresse;

    /** Numero d'identification fiscale (facultatif). */
    @Size(max = 30, message = "30 caractères maximum")
    @Column(length = 30)
    private String nif;

    /** Numero statistique (facultatif). */
    @Size(max = 30, message = "30 caractères maximum")
    @Column(length = 30)
    private String stat;

    @Column(nullable = false)
    private boolean actif = true;

    @Column(name = "date_creation", nullable = false, insertable = false, updatable = false)
    private LocalDateTime dateCreation;
}
