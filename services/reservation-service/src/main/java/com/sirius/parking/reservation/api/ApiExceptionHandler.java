package com.sirius.parking.reservation.api;

import com.sirius.parking.reservation.service.InvalidReservationException;
import com.sirius.parking.reservation.service.PlaceUnavailableException;
import com.sirius.parking.reservation.service.ReservationNotFoundException;
import com.sirius.parking.reservation.service.ReservationStateException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(PlaceUnavailableException.class)
    public ResponseEntity<Map<String, String>> conflict(PlaceUnavailableException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("erreur", e.getMessage()));
    }

    @ExceptionHandler(ReservationStateException.class)
    public ResponseEntity<Map<String, String>> state(ReservationStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("erreur", e.getMessage()));
    }

    @ExceptionHandler(InvalidReservationException.class)
    public ResponseEntity<Map<String, String>> invalid(InvalidReservationException e) {
        return ResponseEntity.badRequest().body(Map.of("erreur", e.getMessage()));
    }

    @ExceptionHandler(ReservationNotFoundException.class)
    public ResponseEntity<Map<String, String>> notFound(ReservationNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("erreur", e.getMessage()));
    }
}
