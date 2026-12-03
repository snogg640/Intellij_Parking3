package com.sirius.parking.acces.api;

import com.sirius.parking.acces.evenement.EvenementAcces;
import com.sirius.parking.acces.evenement.EvenementPublisher;
import com.sirius.parking.acces.qr.QrRefuseException;
import com.sirius.parking.acces.qr.QrService;
import com.sirius.parking.acces.qr.QrService.ContenuQr;
import com.sirius.parking.acces.qr.QrService.QrEmis;
import com.sirius.parking.acces.reservation.ReservationClient;
import com.sirius.parking.acces.reservation.ReservationVue;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Règles du cas d'usage sécurité : QR pour une réservation payée, puis contrôle QR + plaque à la borne. */
@Service
public class ControleAcces {

    private static final Logger log = LoggerFactory.getLogger(ControleAcces.class);

    private final QrService qrs;
    private final ReservationClient reservations;
    private final EvenementPublisher evenements;
    private final Clock horloge;
    private final Duration toleranceEntree;
    /** Entrées vues par ce service (réservation -> heure) : durée calculée à la sortie. */
    private final Map<Long, Instant> entrees = new ConcurrentHashMap<>();

    public ControleAcces(QrService qrs, ReservationClient reservations, EvenementPublisher evenements,
                         Clock horloge, @Value("${sirius.acces.tolerance-entree}") Duration toleranceEntree) {
        this.qrs = qrs;
        this.reservations = reservations;
        this.evenements = evenements;
        this.horloge = horloge;
        this.toleranceEntree = toleranceEntree;
    }

    /** Abonné connecté (MFA) : QR pour SA réservation, seulement si elle est payée et pas terminée. */
    public QrEmis emettreQr(String abonne, String plaque, String jetonAbonne, long reservationId) {
        if (plaque == null || plaque.isBlank()) {
            throw new DemandeRefuseeException(HttpStatus.BAD_REQUEST, "Aucune plaque dans le profil de l'abonné");
        }
        ReservationVue r = reservations.lireCommeAbonne(reservationId, jetonAbonne)
                .filter(x -> abonne.equals(x.userId()))
                .orElseThrow(() -> new DemandeRefuseeException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if (!r.payee()) {
            throw new DemandeRefuseeException(HttpStatus.CONFLICT, "Réservation non payée (statut " + r.status() + ")");
        }
        if (!horloge.instant().isBefore(r.endTime())) {
            throw new DemandeRefuseeException(HttpStatus.CONFLICT, "Réservation terminée");
        }
        return qrs.emettre(abonne, reservationId, normaliser(plaque));
    }

    /** Borne (compte machine) : décide d'ouvrir ou non, et publie l'événement. */
    public Decision controler(DemandeControle d) {
        Instant maintenant = horloge.instant();
        String sens = d.sens().name();
        ContenuQr qr;
        try {
            qr = qrs.verifierEtConsommer(d.qr());
        } catch (QrRefuseException e) {
            return refuser(e.getMessage(), null, null, d, maintenant);
        }
        if (!normaliser(d.plaqueLue()).equals(qr.plaque())) {
            return refuser("Plaque lue (" + d.plaqueLue() + ") différente de celle de l'abonné",
                    qr.reservationId(), qr.abonne(), d, maintenant);
        }
        ReservationVue r = reservations.lireCommeService(qr.reservationId()).orElse(null);
        if (r == null || !qr.abonne().equals(r.userId())) {
            return refuser("Réservation introuvable pour cet abonné", qr.reservationId(), qr.abonne(), d, maintenant);
        }
        if (!r.payee()) {
            return refuser("Réservation non payée (statut " + r.status() + ")", r.id(), r.userId(), d, maintenant);
        }
        if (d.sens() == DemandeControle.Sens.ENTREE
                && (maintenant.isBefore(r.startTime().minus(toleranceEntree)) || !maintenant.isBefore(r.endTime()))) {
            return refuser("Hors du créneau réservé", r.id(), r.userId(), d, maintenant);
        }

        Instant entreeA = null;
        Long duree = null;
        if (d.sens() == DemandeControle.Sens.ENTREE) {
            entrees.put(r.id(), maintenant);
        } else {
            entreeA = entrees.remove(r.id());
            duree = entreeA == null ? null : Duration.between(entreeA, maintenant).toSeconds();
        }
        evenements.publier(new EvenementAcces(sens, sens, r.id(), r.userId(), qr.plaque(), r.parkingId(),
                r.placeId(), d.borneId(), null, maintenant, entreeA, duree));
        log.info("OUVERTURE {} réservation {} borne {}", sens, r.id(), d.borneId());
        return Decision.ouverture(r.id());
    }

    private Decision refuser(String raison, Long reservationId, String abonne, DemandeControle d, Instant quand) {
        evenements.publier(new EvenementAcces(EvenementAcces.REFUS, d.sens().name(), reservationId, abonne,
                normaliser(d.plaqueLue()), null, null, d.borneId(), raison, quand, null, null));
        log.warn("REFUS {} borne {} : {}", d.sens(), d.borneId(), raison);
        return Decision.refus(raison, reservationId);
    }

    /** « ab 123 cd », « AB123CD » et « AB-123-CD » désignent la même plaque. */
    static String normaliser(String plaque) {
        String p = plaque == null ? "" : plaque.toUpperCase().replaceAll("[^A-Z0-9]", "");
        return p.matches("[A-Z]{2}[0-9]{3}[A-Z]{2}")
                ? p.substring(0, 2) + "-" + p.substring(2, 5) + "-" + p.substring(5) : p;
    }
}
