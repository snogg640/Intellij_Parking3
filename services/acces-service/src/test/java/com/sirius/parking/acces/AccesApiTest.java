package com.sirius.parking.acces;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sirius.parking.acces.evenement.EvenementPublisher;
import com.sirius.parking.acces.reservation.ReservationClient;
import com.sirius.parking.acces.reservation.ReservationVue;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccesApiTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ReservationClient reservations;   // reservation-service simulé

    @MockitoBean
    EvenementPublisher evenements;    // Kafka simulé : on vérifie ce qui serait publié

    static final long RID = 42;

    static JwtRequestPostProcessor abonne(String sub, String plaque) {
        return jwt().jwt(j -> j.subject(sub).claim("plaque", plaque))
                .authorities(new SimpleGrantedAuthority("ROLE_abonne"));
    }

    static JwtRequestPostProcessor borne() {
        return jwt().jwt(j -> j.subject("service-account-borne"))
                .authorities(new SimpleGrantedAuthority("ROLE_borne"));
    }

    static ReservationVue reservation(String userId, String statut) {
        Instant now = Instant.now();
        return new ReservationVue(RID, userId, "P1", "A12", now.minus(Duration.ofMinutes(5)),
                now.plus(Duration.ofHours(2)), statut);
    }

    @BeforeEach
    void reservationPayeeDAlice() {
        when(reservations.lireCommeAbonne(anyLong(), anyString())).thenReturn(Optional.of(reservation("alice", "PAID")));
        when(reservations.lireCommeService(anyLong())).thenReturn(Optional.of(reservation("alice", "PAID")));
    }

    String demanderQr(JwtRequestPostProcessor qui) throws Exception {
        String rep = mvc.perform(post("/acces/qr").with(qui).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservationId\":" + RID + "}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(rep, "$.qr");
    }

    org.springframework.test.web.servlet.ResultActions controler(String qr, String plaque, String sens) throws Exception {
        return mvc.perform(post("/acces/controle").with(borne()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"qr":"%s","plaqueLue":"%s","borneId":"P1-entree","sens":"%s"}
                        """.formatted(qr, plaque, sens)));
    }

    // --- Qui peut appeler quoi ------------------------------------------------------

    @Test
    void sansJetonRefuse401() throws Exception {
        mvc.perform(post("/acces/qr").contentType(MediaType.APPLICATION_JSON).content("{\"reservationId\":1}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/acces/controle").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void santeAccessibleSansJeton() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void unAbonneNePeutPasSeFaireBorne() throws Exception {
        String qr = demanderQr(abonne("alice", "AB-123-CD"));
        mvc.perform(post("/acces/controle").with(abonne("alice", "AB-123-CD")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qr\":\"" + qr + "\",\"plaqueLue\":\"AB-123-CD\",\"borneId\":\"x\",\"sens\":\"ENTREE\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void uneBorneNePeutPasDemanderDeQr() throws Exception {
        mvc.perform(post("/acces/qr").with(borne()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservationId\":" + RID + "}"))
                .andExpect(status().isForbidden());
    }

    // --- Demande de QR --------------------------------------------------------------

    @Test
    void pasDeQrPourUneReservationNonPayee() throws Exception {
        when(reservations.lireCommeAbonne(anyLong(), anyString())).thenReturn(Optional.of(reservation("alice", "CONFIRMED")));
        mvc.perform(post("/acces/qr").with(abonne("alice", "AB-123-CD")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservationId\":" + RID + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.erreur").value("Réservation non payée (statut CONFIRMED)"));
    }

    @Test
    void pasDeQrPourLaReservationDUnAutre() throws Exception {
        when(reservations.lireCommeAbonne(anyLong(), anyString())).thenReturn(Optional.empty());   // 404 côté Réservation
        mvc.perform(post("/acces/qr").with(abonne("bob", "EF-456-GH")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservationId\":" + RID + "}"))
                .andExpect(status().isNotFound());
    }

    // --- Contrôle à la borne --------------------------------------------------------

    @Test
    void entreeAutoriseeAvecQrEtBonnePlaque() throws Exception {
        String qr = demanderQr(abonne("alice", "AB-123-CD"));
        controler(qr, "ab 123 cd", "ENTREE")
                .andExpect(jsonPath("$.decision").value("OUVERTURE"))
                .andExpect(jsonPath("$.reservationId").value(RID));
        verify(evenements).publier(argThat(e -> e.type().equals("ENTREE") && e.reservationId() == RID
                && e.plaque().equals("AB-123-CD")));
    }

    @Test
    void qrRejoueRefuse() throws Exception {
        String qr = demanderQr(abonne("alice", "AB-123-CD"));
        controler(qr, "AB-123-CD", "ENTREE").andExpect(jsonPath("$.decision").value("OUVERTURE"));
        controler(qr, "AB-123-CD", "ENTREE")
                .andExpect(jsonPath("$.decision").value("REFUS"))
                .andExpect(jsonPath("$.raison").value("QR déjà utilisé"));
        verify(evenements).publier(argThat(e -> e.type().equals("REFUS") && e.raison().equals("QR déjà utilisé")));
    }

    @Test
    void mauvaisePlaqueRefuseeEtQrBrule() throws Exception {
        String qr = demanderQr(abonne("alice", "AB-123-CD"));
        controler(qr, "ZZ-999-ZZ", "ENTREE")
                .andExpect(jsonPath("$.decision").value("REFUS"))
                .andExpect(jsonPath("$.raison").value("Plaque lue (ZZ-999-ZZ) différente de celle de l'abonné"));
        // Le QR a servi une fois : même avec la bonne plaque, il ne marche plus.
        controler(qr, "AB-123-CD", "ENTREE").andExpect(jsonPath("$.raison").value("QR déjà utilisé"));
    }

    @Test
    void reservationAnnuleeApresLeQrRefusee() throws Exception {
        String qr = demanderQr(abonne("alice", "AB-123-CD"));
        when(reservations.lireCommeService(anyLong())).thenReturn(Optional.of(reservation("alice", "CANCELLED")));
        controler(qr, "AB-123-CD", "ENTREE")
                .andExpect(jsonPath("$.decision").value("REFUS"))
                .andExpect(jsonPath("$.raison").value("Réservation non payée (statut CANCELLED)"));
    }

    @Test
    void qrFalsifieRefuseSansAppelerReservation() throws Exception {
        controler("eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhbGljZSJ9.c2lnbmF0dXJl", "AB-123-CD", "ENTREE")
                .andExpect(jsonPath("$.decision").value("REFUS"))
                .andExpect(jsonPath("$.raison").value("QR non authentique (signature invalide)"));
        verify(reservations, never()).lireCommeService(anyLong());
    }

    @Test
    void entreePuisSortieDonneLaDuree() throws Exception {
        controler(demanderQr(abonne("alice", "AB-123-CD")), "AB-123-CD", "ENTREE")
                .andExpect(jsonPath("$.decision").value("OUVERTURE"));
        controler(demanderQr(abonne("alice", "AB-123-CD")), "AB-123-CD", "SORTIE")
                .andExpect(jsonPath("$.decision").value("OUVERTURE"));
        verify(evenements).publier(argThat(e -> e.type().equals("SORTIE") && e.entreeA() != null
                && e.dureeSecondes() != null));
    }

    @Test
    void entreeHorsCreneauRefusee() throws Exception {
        String qr = demanderQr(abonne("alice", "AB-123-CD"));
        Instant now = Instant.now();
        when(reservations.lireCommeService(anyLong())).thenReturn(Optional.of(new ReservationVue(RID, "alice", "P1",
                "A12", now.plus(Duration.ofHours(3)), now.plus(Duration.ofHours(5)), "PAID")));
        controler(qr, "AB-123-CD", "ENTREE")
                .andExpect(jsonPath("$.decision").value("REFUS"))
                .andExpect(jsonPath("$.raison").value("Hors du créneau réservé"));
    }
}
