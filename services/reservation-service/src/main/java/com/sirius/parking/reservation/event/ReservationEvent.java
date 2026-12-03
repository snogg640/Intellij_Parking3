package com.sirius.parking.reservation.event;

import java.time.Instant;

/** Message publié sur le topic Kafka « reservations » (sérialisé en JSON). */
public record ReservationEvent(
        String type,
        Long reservationId,
        String userId,
        String parkingId,
        String placeId,
        Instant startTime,
        Instant endTime,
        Instant occurredAt) {

    public static final String CREATED = "RESERVATION_CREATED";
    public static final String PAID = "RESERVATION_PAID";
}
