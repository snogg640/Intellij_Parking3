package com.sirius.parking.acces.api;

import org.springframework.http.HttpStatus;

/** Demande de QR refusée (réservation introuvable, non payée…) avec le code HTTP à renvoyer. */
public class DemandeRefuseeException extends RuntimeException {

    private final HttpStatus statut;

    public DemandeRefuseeException(HttpStatus statut, String message) {
        super(message);
        this.statut = statut;
    }

    public HttpStatus statut() {
        return statut;
    }
}
