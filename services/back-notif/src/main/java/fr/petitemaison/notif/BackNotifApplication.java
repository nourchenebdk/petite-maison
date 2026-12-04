package fr.petitemaison.notif;

import java.time.Clock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * Service back-notif : centres d'intérêt des membres (US3) et notification des
 * annonces de troc publiées, à tous les intéressés sauf l'auteur (US4).
 */
@SpringBootApplication
public class BackNotifApplication {

    public static void main(String[] args) {
        SpringApplication.run(BackNotifApplication.class, args);
    }

    /** Horloge injectée : rend les dates testables (Clock.fixed dans les tests). */
    @Bean
    Clock horloge() {
        return Clock.systemUTC();
    }
}
