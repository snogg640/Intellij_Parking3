package com.sirius.parking.reservation.securite;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Chaque requête doit porter un jeton Keycloak (realm sirius-parking) :
 * signature vérifiée avec les clés publiques de Keycloak, émetteur attendu,
 * pas expiré, et destiné à l'API (audience sirius-api).
 * Les rôles du realm (abonne, gestionnaire, service-acces…) deviennent ROLE_xxx.
 */
@Configuration
@EnableMethodSecurity
public class SecuriteConfig {

    @Bean
    SecurityFilterChain filtre(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable())   // pas de cookie de session : CSRF sans objet avec un jeton Bearer
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                    .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                    .anyRequest().authenticated())
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(rolesKeycloak())));
        return http.build();
    }

    @Bean
    JwtDecoder jwtDecoder(@Value("${sirius.securite.jwk-set-uri}") String jwkSetUri,
                          @Value("${sirius.securite.issuer}") String issuer,
                          @Value("${sirius.securite.audience}") String audience) {
        NimbusJwtDecoder decodeur = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decodeur.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),   // émetteur + dates (exp, nbf)
                new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(audience))));
        return decodeur;
    }

    /** realm_access.roles du jeton Keycloak -> ROLE_abonne, ROLE_gestionnaire… ; nom = sub. */
    static Converter<Jwt, AbstractAuthenticationToken> rolesKeycloak() {
        return jwt -> {
            Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
            Object roles = realmAccess == null ? null : realmAccess.get("roles");
            List<SimpleGrantedAuthority> autorites = roles instanceof Collection<?> liste
                    ? liste.stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList()
                    : List.of();
            return new JwtAuthenticationToken(jwt, autorites, jwt.getSubject());
        };
    }
}
