package mg.working.harahara.securite;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity // permet @PreAuthorize("hasRole('ADMIN')") sur les services
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                // Ressources publiques
                .requestMatchers("/login", "/webjars/**", "/css/**", "/js/**", "/images/**", "/favicon.ico", "/error").permitAll()
                // Acces par module
                // Receptions : saisie (MAKER) et controle (CHECKER) filtres par @PreAuthorize
                .requestMatchers("/achats/**").hasAnyRole("ADMIN", "ACHETEUR")
                // Fabrication (ordres, nomenclatures, ouvriers) : saisie (MAKER) et controle (CHECKER)
                // des ordres filtres par @PreAuthorize
                .requestMatchers("/fabrication/**").hasAnyRole("ADMIN", "GESTIONNAIRE_STOCK")
                // Ventes et clients ; l'approbation des ventes hors regles est reservee aux
                // CHECKER / ADMIN par @PreAuthorize dans VenteController
                .requestMatchers("/ventes/**", "/clients/**").hasAnyRole("ADMIN", "VENDEUR")
                // Inventaires : le CHECKER y accede pour valider ; actions filtrees par @PreAuthorize
                .requestMatchers("/stock/inventaires/**").hasAnyRole("ADMIN", "ACHETEUR", "GESTIONNAIRE_STOCK", "CHECKER")
                // Stock, entrepots et transferts : l'acheteur consulte (effet de ses receptions), les
                // ecritures sont reservees a ADMIN / GESTIONNAIRE_STOCK par @PreAuthorize
                .requestMatchers("/stock/**").hasAnyRole("ADMIN", "ACHETEUR", "GESTIONNAIRE_STOCK")
                // Catalogue partage : consulte par les achats et le stock
                .requestMatchers("/articles/**").hasAnyRole("ADMIN", "ACHETEUR", "GESTIONNAIRE_STOCK")
                .requestMatchers("/admin/**").hasRole("ADMIN")
                // Tout le reste : il suffit d'etre connecte
                .anyRequest().authenticated())
            .formLogin(form -> form
                .loginPage("/login")
                // true : toujours aller a l'accueil apres connexion (evite d'atterrir sur une
                // requete annexe du navigateur, ex. /.well-known/... ou /favicon.ico)
                .defaultSuccessUrl("/", true)
                .failureUrl("/login?erreur")
                .permitAll())
            .logout(logout -> logout
                .logoutUrl("/logout")
                .logoutSuccessUrl("/login?deconnecte")
                .deleteCookies("JSESSIONID")
                .permitAll())
            .exceptionHandling(ex -> ex.accessDeniedPage("/acces-refuse"));

        return http.build();
    }

    /** Encodeur "{bcrypt}..." : permet de changer d'algorithme plus tard sans casser les anciens mots de passe. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
