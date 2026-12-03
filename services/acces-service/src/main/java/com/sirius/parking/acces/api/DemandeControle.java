package com.sirius.parking.acces.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Ce que la borne envoie : le QR lu sur le téléphone et la plaque lue par sa caméra. */
public record DemandeControle(
        @NotBlank String qr,
        @NotBlank String plaqueLue,
        @NotBlank String borneId,
        @NotNull Sens sens) {

    public enum Sens { ENTREE, SORTIE }
}
