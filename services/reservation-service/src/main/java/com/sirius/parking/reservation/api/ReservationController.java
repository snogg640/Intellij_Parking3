package com.sirius.parking.reservation.api;

import com.sirius.parking.reservation.domain.Reservation;
import com.sirius.parking.reservation.service.ReservationNotFoundException;
import com.sirius.parking.reservation.service.ReservationService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * API des réservations. L'appelant est toujours identifié par son jeton Keycloak :
 * auth.getName() = sub du jeton (identifiant de l'abonné), jamais une valeur envoyée par le client.
 */
@RestController
@RequestMapping("/reservations")
public class ReservationController {

    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize("hasRole('abonne')")
    public ResponseEntity<Reservation> create(@Valid @RequestBody CreateReservationRequest req, Authentication auth) {
        Reservation r = service.create(auth.getName(), req.parkingId(), req.placeId(), req.startTime(), req.endTime());
        return ResponseEntity.created(URI.create("/reservations/" + r.getId())).body(r);
    }

    /** Titulaire, gestionnaire ou service Accès (contrôle à la borne). Sinon 404 : on ne dit pas qu'elle existe. */
    @GetMapping("/{id}")
    public Reservation get(@PathVariable Long id, Authentication auth) {
        Reservation r = service.get(id);
        boolean autorise = r.getUserId().equals(auth.getName())
                || aRole(auth, "gestionnaire") || aRole(auth, "service-acces");
        if (!autorise) {
            throw new ReservationNotFoundException(id);
        }
        return r;
    }

    /** Un abonné ne voit que ses réservations ; le gestionnaire voit tout. */
    @GetMapping
    public List<Reservation> list(Authentication auth) {
        return aRole(auth, "gestionnaire") ? service.list() : service.listForUser(auth.getName());
    }

    @PostMapping("/{id}/paiement")
    @PreAuthorize("hasRole('abonne')")
    public Reservation pay(@PathVariable Long id, Authentication auth) {
        return service.pay(id, auth.getName());
    }

    private static boolean aRole(Authentication auth, String role) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
    }
}
