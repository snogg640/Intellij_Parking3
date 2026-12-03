package com.sirius.parking.reservation.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Utilisé hors infrastructure (sirius.kafka.enabled=false) : affiche l'événement au lieu de l'envoyer. */
@Component
@ConditionalOnProperty(name = "sirius.kafka.enabled", havingValue = "false")
public class LogReservationEventPublisher implements ReservationEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(LogReservationEventPublisher.class);

    @Override
    public void publish(ReservationEvent event) {
        log.info("[Kafka désactivé] événement : {}", event);
    }
}
