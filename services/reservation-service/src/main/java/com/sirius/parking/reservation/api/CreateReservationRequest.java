package com.sirius.parking.reservation.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/** L'abonné n'est pas dans la requête : il vient du jeton Keycloak (sub). */
public record CreateReservationRequest(
        @NotBlank String parkingId,
        @NotBlank String placeId,
        @NotNull Instant startTime,
        @NotNull Instant endTime) {
}
