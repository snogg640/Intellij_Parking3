package com.sirius.parking.acces.evenement;

import java.time.Instant;

/**
 * Message publié sur le topic Kafka « acces » (JSON, champs nuls omis).
 *  - type ENTREE / SORTIE : passage autorisé (base du KPI durée moyenne de stationnement) ;
 *  - type REFUS : tentative refusée, avec la raison (journal de sécurité).
 * Sur une SORTIE, entreeA et dureeSecondes sont remplis si l'entrée a été vue par ce service.
 */
public record EvenementAcces(
        String type,
        String sens,
        Long reservationId,
        String userId,
        String plaque,
        String parkingId,
        String placeId,
        String borneId,
        String raison,
        Instant horodatage,
        Instant entreeA,
        Long dureeSecondes) {

    public static final String ENTREE = "ENTREE";
    public static final String SORTIE = "SORTIE";
    public static final String REFUS = "REFUS";
}
