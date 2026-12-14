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
                // Acces par module (les regles du stock, de la fabrication et des ventes
                // s'ajoutent ici avec leurs modules, sur le modele de Tantana)
                .requestMatchers("/achats/**").hasAnyRole("ADMIN", "ACHETEUR")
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
