package ru.clinic.repairs.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;

import java.util.Collection;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ClinicRealmRolesTest {

    @Test
    void mapsRealmAccessFromAccessTokenClaims() {
        Collection<GrantedAuthority> roles = ClinicRealmRoles.fromClaims(Map.of(
                "realm_access", Map.of("roles", java.util.List.of("RECEPTIONIST", "default-roles-clinic"))));
        assertThat(roles).extracting(GrantedAuthority::getAuthority).contains("ROLE_RECEPTIONIST");
    }

    @Test
    void emptyWhenUserinfoStyleClaimsWithoutRealmAccess() {
        assertThat(ClinicRealmRoles.fromClaims(Map.of("sub", "receptionist"))).isEmpty();
    }
}