package com.sirius.parking.acces.qr;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.SecureRandom;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * QR d'accès = petit jeton signé (JWT HS256) que le téléphone affiche à la borne.
 *  - signé avec une clé aléatoire de 256 bits tirée au démarrage, gardée en mémoire seulement
 *    (jamais écrite) : personne d'autre que ce service ne peut fabriquer un QR valide ;
 *  - valable peu de temps (2 min par défaut) : une capture d'écran périme vite ;
 *  - usage unique (jti) : la première présentation à une borne le « brûle », même si
 *    l'accès est refusé pour une autre raison.
 * Un redémarrage du service change la clé : les QR en cours deviennent invalides (l'abonné
 * en redemande un), ce qui est voulu.
 */
@Service
public class QrService {

    static final String EMETTEUR = "sirius-acces";

    private final byte[] cle = new byte[32];
    private final Clock horloge;
    private final Duration duree;
    /** jti déjà présentés -> date d'expiration (purgés une fois expirés). */
    private final Map<String, Instant> utilises = new ConcurrentHashMap<>();

    public QrService(Clock horloge, @Value("${sirius.acces.duree-qr}") Duration duree) {
        new SecureRandom().nextBytes(cle);
        this.horloge = horloge;
        this.duree = duree;
    }

    public record QrEmis(String qr, Instant expireA) {
    }

    public record ContenuQr(String jti, String abonne, long reservationId, String plaque) {
    }

    public QrEmis emettre(String abonne, long reservationId, String plaque) {
        Instant maintenant = horloge.instant();
        Instant expire = maintenant.plus(duree);
        JWTClaimsSet contenu = new JWTClaimsSet.Builder()
                .issuer(EMETTEUR)
                .jwtID(UUID.randomUUID().toString())
                .subject(abonne)
                .issueTime(Date.from(maintenant))
                .expirationTime(Date.from(expire))
                .claim("rid", reservationId)
                .claim("plaque", plaque)
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), contenu);
            jwt.sign(new MACSigner(cle));
            return new QrEmis(jwt.serialize(), expire);
        } catch (JOSEException e) {
            throw new IllegalStateException("Signature du QR impossible", e);
        }
    }

    /**
     * Vérifie le QR présenté à la borne et le marque utilisé.
     * @throws QrRefuseException avec la raison, lisible par l'exploitant
     */
    public ContenuQr verifierEtConsommer(String qr) {
        SignedJWT jwt;
        JWTClaimsSet contenu;
        try {
            jwt = SignedJWT.parse(qr);
            contenu = jwt.getJWTClaimsSet();
        } catch (ParseException e) {
            throw new QrRefuseException("QR illisible");
        }
        try {
            if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(new MACVerifier(cle))) {
                throw new QrRefuseException("QR non authentique (signature invalide)");
            }
        } catch (JOSEException e) {
            throw new QrRefuseException("QR non authentique (signature invalide)");
        }
        Instant maintenant = horloge.instant();
        Date exp = contenu.getExpirationTime();
        if (!EMETTEUR.equals(contenu.getIssuer()) || exp == null || contenu.getJWTID() == null) {
            throw new QrRefuseException("QR non authentique (contenu incomplet)");
        }
        if (!maintenant.isBefore(exp.toInstant())) {
            throw new QrRefuseException("QR expiré");
        }
        utilises.values().removeIf(e -> e.isBefore(maintenant));
        if (utilises.putIfAbsent(contenu.getJWTID(), exp.toInstant()) != null) {
            throw new QrRefuseException("QR déjà utilisé");
        }
        try {
            return new ContenuQr(contenu.getJWTID(), contenu.getSubject(),
                    contenu.getLongClaim("rid"), contenu.getStringClaim("plaque"));
        } catch (ParseException e) {
            throw new QrRefuseException("QR non authentique (contenu incomplet)");
        }
    }
}
