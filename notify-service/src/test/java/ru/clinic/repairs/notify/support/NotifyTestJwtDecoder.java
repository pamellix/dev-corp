package ru.clinic.repairs.notify.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@TestConfiguration
public class NotifyTestJwtDecoder {

    public static final String ISSUER = "http://127.0.0.1:8083/realms/clinic";
    public static final String AUDIENCE = "notify-service";

    public static final String CALLER = "jwt-notify-caller";
    public static final String HUMAN = "jwt-human";
    public static final String WRONG_AUDIENCE = "jwt-wrong-aud";

    @Bean
    @Primary
    JwtDecoder jwtDecoder() {
        return token -> {
            Jwt jwt = switch (token) {
                case CALLER -> jwt(List.of("NOTIFY_CALLER"), AUDIENCE);
                case HUMAN -> jwt(List.of("RECEPTIONIST"), AUDIENCE);
                case WRONG_AUDIENCE -> jwt(List.of("NOTIFY_CALLER"), "repair-service");
                default -> throw new JwtException("неизвестный тестовый JWT");
            };
            validate(jwt);
            return jwt;
        };
    }

    private static void validate(Jwt jwt) {
        if (!ISSUER.equals(jwt.getIssuer().toString())) {
            throw new JwtException("invalid issuer");
        }
        if (!jwt.getAudience().contains(AUDIENCE)) {
            throw new JwtException("invalid audience");
        }
    }

    static Jwt jwt(List<String> roles, String audience) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("test")
                .header("alg", "none")
                .issuer(ISSUER)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(3600))
                .subject("service-account")
                .claim("preferred_username", "service-account-clinic-notify")
                .claim("aud", audience)
                .claim("realm_access", Map.of("roles", roles))
                .build();
    }
}