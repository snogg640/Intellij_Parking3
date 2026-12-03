package com.sirius.parking.reservation.service;

import com.sirius.parking.reservation.domain.Reservation;
import com.sirius.parking.reservation.domain.ReservationRepository;
import com.sirius.parking.reservation.event.ReservationEvent;
import com.sirius.parking.reservation.event.ReservationEventPublisher;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationService {

    private final ReservationRepository repository;
    private final ReservationEventPublisher publisher;

    public ReservationService(ReservationRepository repository, ReservationEventPublisher publisher) {
        this.repository = repository;
        this.publisher = publisher;
    }

    @Transactional
    public Reservation create(String userId, String parkingId, String placeId, Instant start, Instant end) {
        if (!end.isAfter(start)) {
            throw new InvalidReservationException("La fin doit être après le début");
        }
        if (repository.existsOverlap(parkingId, placeId, start, end)) {
            throw new PlaceUnavailableException(parkingId, placeId);
        }
        Reservation saved = repository.save(new Reservation(userId, parkingId, placeId, start, end));
        publisher.publish(new ReservationEvent(ReservationEvent.CREATED, saved.getId(), userId,
                parkingId, placeId, start, end, Instant.now()));
        return saved;
    }

    @Transactional(readOnly = true)
    public Reservation get(Long id) {
        return repository.findById(id).orElseThrow(() -> new ReservationNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Reservation> list() {
        return repository.findAll();
    }
}
