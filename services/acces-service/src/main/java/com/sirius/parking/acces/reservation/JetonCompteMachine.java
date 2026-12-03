package com.sirius.parking.acces.reservation;

import java.time.Instant;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Jeton du compte machine service-acces (client credentials Keycloak), gardé en cache
 * jusqu'à 30 s avant son expiration. Le secret vient de l'environnement (ACCES_CLIENT_SECRET).
 */
@Component
public class JetonCompteMachine {

    private final RestClient http;
    private final String tokenUri;
    private final String clientId;
    private final String secret;
    private String jeton;
    private Instant expire = Instant.EPOCH;

    public JetonCompteMachine(RestClient.Builder builder,
                              @Value("${sirius.securite.token-uri}") String tokenUri,
                              @Value("${sirius.securite.client-id}") String clientId,
                              @Value("${sirius.securite.client-secret}") String secret) {
        this.http = builder.build();
        this.tokenUri = tokenUri;
        this.clientId = clientId;
        this.secret = secret;
    }

    public synchronized String jeton() {
        if (jeton == null || Instant.now().isAfter(expire.minusSeconds(30))) {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            form.add("client_id", clientId);
            form.add("client_secret", secret);
            Map<?, ?> rep = http.post().uri(tokenUri).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(Map.class);
            jeton = (String) rep.get("access_token");
            expire = Instant.now().plusSeconds(((Number) rep.get("expires_in")).longValue());
        }
        return jeton;
    }
}
