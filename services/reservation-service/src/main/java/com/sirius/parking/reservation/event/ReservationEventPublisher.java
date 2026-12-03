package com.sirius.parking.reservation.event;

public interface ReservationEventPublisher {

    void publish(ReservationEvent event);
}
