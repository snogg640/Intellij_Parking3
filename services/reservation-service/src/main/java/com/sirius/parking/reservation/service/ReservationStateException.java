package com.sirius.parking.reservation.service;

/** Action impossible dans l'état actuel de la réservation (ex. payer deux fois). */
public class ReservationStateException extends RuntimeException {

    public ReservationStateException(String message) {
        super(message);
    }
}
