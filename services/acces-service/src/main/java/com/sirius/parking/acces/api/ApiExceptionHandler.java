package com.sirius.parking.acces.api;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(DemandeRefuseeException.class)
    public ResponseEntity<Map<String, String>> refusee(DemandeRefuseeException e) {
        return ResponseEntity.status(e.statut()).body(Map.of("erreur", e.getMessage()));
    }
}
