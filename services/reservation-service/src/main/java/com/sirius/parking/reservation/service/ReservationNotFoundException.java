package com.sirius.parking.reservation.service;

public class ReservationNotFoundException extends RuntimeException {
    public ReservationNotFoundException(Long id) { super("Réservation " + id + " introuvable"); }
}
