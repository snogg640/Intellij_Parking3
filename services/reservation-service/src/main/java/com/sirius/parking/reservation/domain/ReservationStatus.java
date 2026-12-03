package com.sirius.parking.reservation.domain;

public enum ReservationStatus {
    CONFIRMED,   // place réservée, pas encore payée
    PAID,        // payée : seule une réservation payée ouvre la borne (service Accès)
    CANCELLED
}
