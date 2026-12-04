package fr.petitemaison.troc;

import java.time.Clock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * Service back-troc : publication (US1), consultation (US2) et modération (US5)
 * des annonces de troc communautaire.
 */
@SpringBootApplication
public class BackTrocApplication {

    public static void main(String[] args) {
        SpringApplication.run(BackTrocApplication.class, args);
    }

    /** Horloge injectée : rend les dates testables (Clock.fixed dans les tests). */
    @Bean
    Clock horloge() {
        return Clock.systemUTC();
    }
}
