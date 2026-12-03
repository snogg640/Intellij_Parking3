package com.sirius.parking.acces.reservation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

/** Ce que le service Accès lit d'une réservation (réponse de reservation-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReservationVue(
        Long id,
        String userId,
        String parkingId,
        String placeId,
        Instant startTime,
        Instant endTime,
        String status) {

    public boolean payee() {
        return "PAID".equals(status);
    }
}
