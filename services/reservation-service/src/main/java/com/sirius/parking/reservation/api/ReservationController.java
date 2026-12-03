package com.sirius.parking.reservation.api;

import com.sirius.parking.reservation.domain.Reservation;
import com.sirius.parking.reservation.service.ReservationService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/reservations")
public class ReservationController {

    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<Reservation> create(@Valid @RequestBody CreateReservationRequest req) {
        Reservation r = service.create(req.userId(), req.parkingId(), req.placeId(), req.startTime(), req.endTime());
        return ResponseEntity.created(URI.create("/reservations/" + r.getId())).body(r);
    }

    @GetMapping("/{id}")
    public Reservation get(@PathVariable Long id) {
        return service.get(id);
    }

    @GetMapping
    public List<Reservation> list() {
        return service.list();
    }
}
