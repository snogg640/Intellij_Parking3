package com.sirius.parking.reservation.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record CreateReservationRequest(
        @NotBlank String userId,
        @NotBlank String parkingId,
        @NotBlank String placeId,
        @NotNull Instant startTime,
        @NotNull Instant endTime) {
}
