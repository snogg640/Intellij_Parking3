package com.sirius.parking.acces;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class AccesServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AccesServiceApplication.class, args);
    }

    /** Horloge injectée : les tests peuvent avancer le temps (expiration des QR). */
    @Bean
    Clock horloge() {
        return Clock.systemUTC();
    }
}
