package com.sirius.parking.reservation.service;

public class InvalidReservationException extends RuntimeException {
    public InvalidReservationException(String message) { super(message); }
}
