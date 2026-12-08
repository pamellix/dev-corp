package ru.clinic.repairs.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

@Configuration
class OAuth2JwtConfig {

    @Bean
    JwtDecoder gatewayAccessTokenDecoder(ReactiveClientRegistrationRepository registrations) {
        var registration = registrations.findByRegistrationId("keycloak")
                .blockOptional()
                .orElseThrow(() -> new IllegalStateException("Нужна регистрация OAuth2 client keycloak"));
        String jwkSetUri = registration.getProviderDetails().getJwkSetUri();
        return NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
    }
}