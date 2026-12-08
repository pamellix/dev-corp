package ru.clinic.repairs.gateway.api;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.web.csrf.CsrfToken;

import java.util.Map;
import java.util.Optional;

@RestController
public class SessionController {

    private final Optional<RedisConnectionFactory> redis;

    public SessionController(@Autowired(required = false) RedisConnectionFactory redis) {
        this.redis = Optional.ofNullable(redis);
    }

    @GetMapping("/api/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of(
                "headerName", token.getHeaderName(),
                "parameterName", token.getParameterName(),
                "token", token.getToken());
    }

    @GetMapping("/api/me")
    public Map<String, String> me(Authentication authentication) {
        String username = authentication.getName();
        if (authentication.getPrincipal() instanceof OidcUser oidc
                && oidc.getPreferredUsername() != null
                && !oidc.getPreferredUsername().isBlank()) {
            username = oidc.getPreferredUsername();
        }
        return Map.of("username", username, "role", role(authentication));
    }

    @GetMapping("/livez")
    public Map<String, String> livez() {
        return Map.of("status", "ready");
    }

    @GetMapping("/readyz")
    public ResponseEntity<Map<String, String>> readyz() {
        if (redis.isEmpty()) {
            return ResponseEntity.ok(Map.of("status", "ready"));
        }
        try {
            String pong = redis.get().getConnection().ping();
            if (pong != null && pong.equalsIgnoreCase("PONG")) {
                return ResponseEntity.ok(Map.of("status", "ready"));
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        return ResponseEntity.status(503).body(Map.of("status", "not_ready"));
    }

    private static String role(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .filter(role -> !role.startsWith("default-roles-"))
                .filter(role -> !role.equalsIgnoreCase("offline_access"))
                .filter(role -> !role.equalsIgnoreCase("uma_authorization"))
                .findFirst()
                .orElse("");
    }
}