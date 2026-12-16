package mg.working.harahara.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Lieu de stockage. Gisement simple : le stock est reparti par entrepot, sans zone ni etagere.
 * Un seul entrepot est « principal » : il est propose par defaut dans les saisies.
 */
@Entity
@Table(name = "entrepot")
@Getter
@Setter
@NoArgsConstructor
public class Entrepot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Le nom est obligatoire")
    @Size(max = 100, message = "100 caractères maximum")
    @Column(nullable = false, length = 100)
    private String nom;

    @Size(max = 255, message = "255 caractères maximum")
    @Column(length = 255)
    private String adresse;

    @Column(nullable = false)
    private boolean principal;

    @Column(nullable = false)
    private boolean actif = true;

    @Column(name = "date_creation", nullable = false, insertable = false, updatable = false)
    private LocalDateTime dateCreation;
}
