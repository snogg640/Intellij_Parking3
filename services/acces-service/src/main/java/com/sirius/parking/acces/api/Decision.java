package com.sirius.parking.acces.api;

/** Réponse à la borne : OUVERTURE ou REFUS, avec la raison du refus. */
public record Decision(String decision, String raison, Long reservationId) {

    public static Decision ouverture(long reservationId) {
        return new Decision("OUVERTURE", null, reservationId);
    }

    public static Decision refus(String raison, Long reservationId) {
        return new Decision("REFUS", raison, reservationId);
    }
}
