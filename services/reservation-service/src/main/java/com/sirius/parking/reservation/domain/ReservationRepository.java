package com.sirius.parking.reservation.domain;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    /** Vrai si la place est déjà réservée (confirmée) sur un créneau qui chevauche  */
    @Query("""
            select count(r) > 0 from Reservation r
            where r.parkingId = :parkingId and r.placeId = :placeId
              and r.status = com.sirius.parking.reservation.domain.ReservationStatus.CONFIRMED
              and r.startTime < :end and r.endTime > :start
            """)
    boolean existsOverlap(@Param("parkingId") String parkingId,
                          @Param("placeId") String placeId,
                          @Param("start") Instant start,
                          @Param("end") Instant end);
}
