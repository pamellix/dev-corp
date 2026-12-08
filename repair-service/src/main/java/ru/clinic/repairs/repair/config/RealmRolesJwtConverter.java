package ru.clinic.repairs.repair.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class RealmRolesJwtConverter {

    private static final Set<String> HUMAN_ROLES =
            Set.of("RECEPTIONIST", "LEAD", "TECHNICIAN", "ADMIN");

    private RealmRolesJwtConverter() {
    }

    static Converter<Jwt, AbstractAuthenticationToken> humanRolesConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setPrincipalClaimName("preferred_username");
        converter.setJwtGrantedAuthoritiesConverter(RealmRolesJwtConverter::humanAuthorities);
        return converter;
    }

    private static Collection<GrantedAuthority> humanAuthorities(Jwt jwt) {
        return realmRoles(jwt, HUMAN_ROLES).stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .collect(Collectors.toSet());
    }

    @SuppressWarnings("unchecked")
    private static Set<String> realmRoles(Jwt jwt, Set<String> allowed) {
        Object realmAccess = jwt.getClaims().get("realm_access");
        if (!(realmAccess instanceof Map<?, ?> realmMap)) {
            return Set.of();
        }
        Object roles = realmMap.get("roles");
        if (!(roles instanceof Collection<?> collection)) {
            return Set.of();
        }
        return collection.stream()
                .map(String::valueOf)
                .map(String::trim)
                .map(role -> role.toUpperCase(Locale.ROOT))
                .filter(allowed::contains)
                .collect(Collectors.toSet());
    }
}