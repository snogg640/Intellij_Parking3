package com.sirius.parking.acces.evenement;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Hors infrastructure (sirius.kafka.enabled=false) : affiche l'événement au lieu de l'envoyer. */
@Component
@ConditionalOnProperty(name = "sirius.kafka.enabled", havingValue = "false")
public class LogEvenementPublisher implements EvenementPublisher {

    private static final Logger log = LoggerFactory.getLogger(LogEvenementPublisher.class);

    @Override
    public void publier(EvenementAcces evenement) {
        log.info("[Kafka désactivé] événement : {}", evenement);
    }
}
