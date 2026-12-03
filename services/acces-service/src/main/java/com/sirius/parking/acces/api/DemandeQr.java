package com.sirius.parking.acces.api;

import jakarta.validation.constraints.NotNull;

public record DemandeQr(@NotNull Long reservationId) {
}
