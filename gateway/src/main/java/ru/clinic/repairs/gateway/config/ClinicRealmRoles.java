package ru.clinic.repairs.gateway.config;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

final class ClinicRealmRoles {

    private ClinicRealmRoles() {
    }

  @SuppressWarnings("unchecked")
    static Collection<GrantedAuthority> fromClaims(Map<String, Object> claims) {
        if (claims == null || claims.isEmpty()) {
            return List.of();
        }
        Object realmAccess = claims.get("realm_access");
        if (!(realmAccess instanceof Map<?, ?> realmMap)) {
            return List.of();
        }
        Object roles = realmMap.get("roles");
        if (!(roles instanceof Collection<?> collection)) {
            return List.of();
        }
        return collection.stream()
                .map(String::valueOf)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(String::toUpperCase)
                .distinct()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .collect(Collectors.toSet());
    }
}