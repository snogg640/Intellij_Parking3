package com.sirius.parking.acces.api;

import com.sirius.parking.acces.qr.QrService.QrEmis;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/acces")
public class AccesController {

    private final ControleAcces controle;

    public AccesController(ControleAcces controle) {
        this.controle = controle;
    }

    /** Appelé par l'application de l'abonné (jeton obtenu avec mot de passe + TOTP). */
    @PostMapping("/qr")
    @PreAuthorize("hasRole('abonne')")
    public QrEmis qr(@Valid @RequestBody DemandeQr demande, JwtAuthenticationToken auth) {
        return controle.emettreQr(auth.getName(), auth.getToken().getClaimAsString("plaque"),
                auth.getToken().getTokenValue(), demande.reservationId());
    }

    /** Appelé par la borne (compte machine Keycloak « borne », client credentials). */
    @PostMapping("/controle")
    @PreAuthorize("hasRole('borne')")
    public Decision controle(@Valid @RequestBody DemandeControle demande) {
        return controle.controler(demande);
    }
}
