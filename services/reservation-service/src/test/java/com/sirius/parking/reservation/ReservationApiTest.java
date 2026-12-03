package com.sirius.parking.reservation;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReservationApiTest {

    @Autowired
    MockMvc mvc;

    /** Jeton Keycloak simulé : sub = identifiant, rôle du realm. */
    private static JwtRequestPostProcessor jeton(String sub, String role) {
        return jwt().jwt(j -> j.subject(sub)).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private static String body(String place, String start, String end) {
        return """
                {"parkingId":"P1","placeId":"%s",
                 "startTime":"%s","endTime":"%s"}
                """.formatted(place, start, end);
    }

    private long reserver(String sub, String place, String start, String end) throws Exception {
        String rep = mvc.perform(post("/reservations").with(jeton(sub, "abonne"))
                        .contentType(MediaType.APPLICATION_JSON).content(body(place, start, end)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(rep, "$.id")).longValue();
    }

    // --- Règles métier (tests d'origine, avec un jeton) -----------------------

    @Test
    void creeUneReservation() throws Exception {
        mvc.perform(post("/reservations").with(jeton("abonne-1", "abonne")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("A12", "2030-01-01T10:00:00Z", "2030-01-01T12:00:00Z")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.userId").value("abonne-1"));
    }

    @Test
    void refuseUnCreneauQuiChevauche() throws Exception {
        reserver("abonne-1", "B01", "2030-02-01T10:00:00Z", "2030-02-01T12:00:00Z");
        mvc.perform(post("/reservations").with(jeton("abonne-2", "abonne")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("B01", "2030-02-01T11:00:00Z", "2030-02-01T13:00:00Z")))
                .andExpect(status().isConflict());
    }

    @Test
    void refuseUneFinAvantLeDebut() throws Exception {
        mvc.perform(post("/reservations").with(jeton("abonne-1", "abonne")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("C05", "2030-03-01T12:00:00Z", "2030-03-01T10:00:00Z")))
                .andExpect(status().isBadRequest());
    }

    // --- Sécurité ---------------------------------------------------------------

    @Test
    void sansJetonRefuse401() throws Exception {
        mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(body("D01", "2030-04-01T10:00:00Z", "2030-04-01T12:00:00Z")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/reservations")).andExpect(status().isUnauthorized());
    }

    @Test
    void santeAccessibleSansJeton() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void lAbonneVientDuJetonPasDeLaRequete() throws Exception {
        String corps = """
                {"userId":"victime","parkingId":"P1","placeId":"D02",
                 "startTime":"2030-04-02T10:00:00Z","endTime":"2030-04-02T12:00:00Z"}
                """;
        mvc.perform(post("/reservations").with(jeton("attaquant", "abonne"))
                        .contentType(MediaType.APPLICATION_JSON).content(corps))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value("attaquant"));
    }

    @Test
    void unCompteMachineNePeutPasReserver() throws Exception {
        mvc.perform(post("/reservations").with(jeton("service-account-borne", "borne"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("D03", "2030-04-03T10:00:00Z", "2030-04-03T12:00:00Z")))
                .andExpect(status().isForbidden());
    }

    @Test
    void chacunNeVoitQueSesReservations() throws Exception {
        long id = reserver("alice", "E01", "2030-05-01T10:00:00Z", "2030-05-01T12:00:00Z");
        reserver("bob", "E02", "2030-05-01T10:00:00Z", "2030-05-01T12:00:00Z");

        mvc.perform(get("/reservations/" + id).with(jeton("alice", "abonne"))).andExpect(status().isOk());
        mvc.perform(get("/reservations/" + id).with(jeton("bob", "abonne"))).andExpect(status().isNotFound());
        mvc.perform(get("/reservations").with(jeton("bob", "abonne")))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].userId").value("bob"));
    }

    @Test
    void leServiceAccesEtLeGestionnairePeuventLire() throws Exception {
        long id = reserver("alice", "E03", "2030-05-02T10:00:00Z", "2030-05-02T12:00:00Z");
        mvc.perform(get("/reservations/" + id).with(jeton("service-account-service-acces", "service-acces")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("alice"));
        mvc.perform(get("/reservations/" + id).with(jeton("gerant", "gestionnaire"))).andExpect(status().isOk());
        mvc.perform(get("/reservations/" + id).with(jeton("service-account-borne", "borne")))
                .andExpect(status().isNotFound());
    }

    // --- Paiement ---------------------------------------------------------------

    @Test
    void paiementParLeTitulaireUneSeuleFois() throws Exception {
        long id = reserver("alice", "F01", "2030-06-01T10:00:00Z", "2030-06-01T12:00:00Z");
        mvc.perform(post("/reservations/" + id + "/paiement").with(jeton("bob", "abonne")))
                .andExpect(status().isNotFound());
        mvc.perform(post("/reservations/" + id + "/paiement").with(jeton("alice", "abonne")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.paidAt").isNotEmpty());
        mvc.perform(post("/reservations/" + id + "/paiement").with(jeton("alice", "abonne")))
                .andExpect(status().isConflict());
    }

    @Test
    void uneReservationPayeeBloqueToujoursLaPlace() throws Exception {
        long id = reserver("alice", "F02", "2030-06-02T10:00:00Z", "2030-06-02T12:00:00Z");
        mvc.perform(post("/reservations/" + id + "/paiement").with(jeton("alice", "abonne")))
                .andExpect(status().isOk());
        mvc.perform(post("/reservations").with(jeton("bob", "abonne")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("F02", "2030-06-02T11:00:00Z", "2030-06-02T13:00:00Z")))
                .andExpect(status().isConflict());
    }
}
