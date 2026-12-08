package ru.clinic.repairs.gateway.api;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Optional;

@RestController
public class SessionController {

    private final Optional<ReactiveRedisConnectionFactory> redis;

    public SessionController(@Autowired(required = false) ReactiveRedisConnectionFactory redis) {
        this.redis = Optional.ofNullable(redis);
    }

    @GetMapping("/api/csrf")
    Mono<Map<String, String>> csrf(ServerWebExchange exchange) {
        Mono<CsrfToken> token = exchange.getAttribute(CsrfToken.class.getName());
        if (token == null) {
            return Mono.empty();
        }
        return token.map(value -> Map.of(
                "headerName", value.getHeaderName(),
                "parameterName", value.getParameterName(),
                "token", value.getToken()));
    }

    @GetMapping("/api/me")
    Mono<Map<String, String>> me(Authentication authentication) {
        if (authentication == null) {
            return Mono.empty();
        }
        String username = authentication.getName();
        if (authentication.getPrincipal() instanceof OidcUser oidc
                && oidc.getPreferredUsername() != null
                && !oidc.getPreferredUsername().isBlank()) {
            username = oidc.getPreferredUsername();
        }
        return Mono.just(Map.of("username", username, "role", role(authentication)));
    }

    @GetMapping("/livez")
    Mono<Map<String, String>> livez() {
        return Mono.just(Map.of("status", "ready"));
    }

    @GetMapping("/readyz")
    Mono<ResponseEntity<Map<String, String>>> readyz() {
        if (redis.isEmpty()) {
            return Mono.just(ResponseEntity.ok(Map.of("status", "ready")));
        }
        return Mono.defer(() -> redis.get().getReactiveConnection().ping())
                .map(pong -> {
                    if (pong != null && pong.equalsIgnoreCase("PONG")) {
                        return ResponseEntity.ok(Map.of("status", "ready"));
                    }
                    return ResponseEntity.status(503).body(Map.of("status", "not_ready"));
                })
                .onErrorResume(ex -> Mono.just(ResponseEntity.status(503).body(Map.of("status", "not_ready"))));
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