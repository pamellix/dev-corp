package ru.clinic.repairs.repair.support;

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
public class RepairTestJwtDecoder {

    public static final String ISSUER = "http://127.0.0.1:8083/realms/clinic";
    public static final String AUDIENCE = "repair-service";

    public static final String RECEPTIONIST = "jwt-receptionist";
    public static final String LEAD = "jwt-lead";
    public static final String TECHNICIAN = "jwt-technician";
    public static final String NO_ROLES = "jwt-no-roles";
    public static final String WRONG_AUDIENCE = "jwt-wrong-aud";

    @Bean
    @Primary
    JwtDecoder jwtDecoder() {
        return token -> {
            Jwt jwt = switch (token) {
                case RECEPTIONIST -> jwt("receptionist", List.of("RECEPTIONIST"), AUDIENCE);
                case LEAD -> jwt("lead", List.of("LEAD"), AUDIENCE);
                case TECHNICIAN -> jwt("technician", List.of("TECHNICIAN"), AUDIENCE);
                case NO_ROLES -> jwt("nobody", List.of(), AUDIENCE);
                case WRONG_AUDIENCE -> jwt("receptionist", List.of("RECEPTIONIST"), "notify-service");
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

    static Jwt jwt(String username, List<String> roles, String audience) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("test")
                .header("alg", "none")
                .issuer(ISSUER)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(3600))
                .subject(username)
                .claim("preferred_username", username)
                .claim("aud", audience)
                .claim("realm_access", Map.of("roles", roles))
                .build();
    }
}