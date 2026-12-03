package com.sirius.parking.acces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sirius.parking.acces.qr.QrRefuseException;
import com.sirius.parking.acces.qr.QrService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class QrServiceTest {

    /** Horloge qu'on avance à la main. */
    static class HorlogeReglable extends Clock {
        Instant maintenant = Instant.parse("2030-01-01T10:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return maintenant; }
    }

    final HorlogeReglable horloge = new HorlogeReglable();
    final QrService qrs = new QrService(horloge, Duration.ofMinutes(2));

    @Test
    void unQrValideEstAccepteUneSeuleFois() {
        String qr = qrs.emettre("alice", 42, "AB-123-CD").qr();
        QrService.ContenuQr contenu = qrs.verifierEtConsommer(qr);
        assertThat(contenu.abonne()).isEqualTo("alice");
        assertThat(contenu.reservationId()).isEqualTo(42);
        assertThat(contenu.plaque()).isEqualTo("AB-123-CD");
        assertThatThrownBy(() -> qrs.verifierEtConsommer(qr)).hasMessage("QR déjà utilisé");
    }

    @Test
    void unQrExpireEstRefuse() {
        String qr = qrs.emettre("alice", 42, "AB-123-CD").qr();
        horloge.maintenant = horloge.maintenant.plus(Duration.ofMinutes(2));
        assertThatThrownBy(() -> qrs.verifierEtConsommer(qr)).hasMessage("QR expiré");
    }

    @Test
    void unQrModifieEstRefuse() {
        String qr = qrs.emettre("alice", 42, "AB-123-CD").qr();
        String[] parties = qr.split("\\.");
        // On remplace le contenu (autre réservation, autre plaque) en gardant l'ancienne signature.
        String faux = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"iss\":\"sirius-acces\",\"jti\":\"x\",\"sub\":\"alice\",\"rid\":7,\"plaque\":\"ZZ-999-ZZ\","
                 + "\"exp\":" + (horloge.maintenant.getEpochSecond() + 60) + "}").getBytes());
        assertThatThrownBy(() -> qrs.verifierEtConsommer(parties[0] + "." + faux + "." + parties[2]))
                .isInstanceOf(QrRefuseException.class).hasMessageContaining("signature invalide");
    }

    @Test
    void unQrSigneParUneAutreInstanceEstRefuse() {
        QrService autre = new QrService(horloge, Duration.ofMinutes(2));   // autre clé (ex. faussaire)
        String qr = autre.emettre("alice", 42, "AB-123-CD").qr();
        assertThatThrownBy(() -> qrs.verifierEtConsommer(qr)).hasMessageContaining("signature invalide");
    }

    @Test
    void unTexteQuelconqueEstRefuse() {
        assertThatThrownBy(() -> qrs.verifierEtConsommer("https://exemple.test")).hasMessage("QR illisible");
    }
}
