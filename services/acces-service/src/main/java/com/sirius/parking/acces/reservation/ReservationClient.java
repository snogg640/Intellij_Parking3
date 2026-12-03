package com.sirius.parking.acces.reservation;

import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** Appels à reservation-service, toujours avec un jeton Keycloak. */
@Component
public class ReservationClient {

    private final RestClient http;
    private final JetonCompteMachine compteMachine;

    public ReservationClient(RestClient.Builder builder, JetonCompteMachine compteMachine,
                             @Value("${sirius.reservation.url}") String url) {
        this.http = builder.baseUrl(url).build();
        this.compteMachine = compteMachine;
    }

    /**
     * Avec le jeton de l'abonné (demande de QR) : reservation-service vérifie lui-même
     * que la réservation est la sienne (sinon 404 -> vide).
     */
    public Optional<ReservationVue> lireCommeAbonne(long id, String jetonAbonne) {
        return lire(id, jetonAbonne);
    }

    /** Avec le compte machine service-acces (contrôle à la borne : il n'y a pas d'abonné connecté). */
    public Optional<ReservationVue> lireCommeService(long id) {
        return lire(id, compteMachine.jeton());
    }

    private Optional<ReservationVue> lire(long id, String jeton) {
        try {
            return Optional.ofNullable(http.get().uri("/reservations/{id}", id)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + jeton)
                    .retrieve().body(ReservationVue.class));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }
}
