package com.sirius.parking.reservation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReservationApiTest {

    @Autowired
    MockMvc mvc;

    private static String body(String place, String start, String end) {
        return """
                {"userId":"junior","parkingId":"P1","placeId":"%s",
                 "startTime":"%s","endTime":"%s"}
                """.formatted(place, start, end);
    }

    @Test
    void creeUneReservation() throws Exception {
        mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(body("A12", "2030-01-01T10:00:00Z", "2030-01-01T12:00:00Z")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void refuseUnCreneauQuiChevauche() throws Exception {
        mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(body("B01", "2030-02-01T10:00:00Z", "2030-02-01T12:00:00Z")))
                .andExpect(status().isCreated());
        mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(body("B01", "2030-02-01T11:00:00Z", "2030-02-01T13:00:00Z")))
                .andExpect(status().isConflict());
    }

    @Test
    void refuseUneFinAvantLeDebut() throws Exception {
        mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(body("C05", "2030-03-01T12:00:00Z", "2030-03-01T10:00:00Z")))
                .andExpect(status().isBadRequest());
    }
}
