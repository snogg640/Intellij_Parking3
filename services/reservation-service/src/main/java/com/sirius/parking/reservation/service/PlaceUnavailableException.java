package com.sirius.parking.reservation.service;

public class PlaceUnavailableException extends RuntimeException {
    public PlaceUnavailableException(String parkingId, String placeId) {
        super("La place " + placeId + " du parking " + parkingId + " est déjà réservée sur ce créneau");
    }
}
