package com.sirius.parking.reservation.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "reservation")
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String userId;

    @Column(nullable = false)
    private String parkingId;

    @Column(nullable = false)
    private String placeId;

    @Column(nullable = false)
    private Instant startTime;

    @Column(nullable = false)
    private Instant endTime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ReservationStatus status = ReservationStatus.CONFIRMED;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    private Instant paidAt;

    protected Reservation() {
        // requis par JPA
    }

    public Reservation(String userId, String parkingId, String placeId, Instant startTime, Instant endTime) {
        this.userId = userId;
        this.parkingId = parkingId;
        this.placeId = placeId;
        this.startTime = startTime;
        this.endTime = endTime;
    }

    public Long getId() { return id; }
    public String getUserId() { return userId; }
    public String getParkingId() { return parkingId; }
    public String getPlaceId() { return placeId; }
    public Instant getStartTime() { return startTime; }
    public Instant getEndTime() { return endTime; }
    public ReservationStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPaidAt() { return paidAt; }

    /** Paiement accepté (simulé : pas encore de prestataire de paiement). */
    public void markPaid(Instant when) {
        this.status = ReservationStatus.PAID;
        this.paidAt = when;
    }
}
