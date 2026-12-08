package ru.clinic.repairs.gateway.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BearerTokenRelayInterceptorTest {

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void addsBearerFromAuthorizedClient() throws Exception {
        OAuth2AuthorizedClientManager manager = mock(OAuth2AuthorizedClientManager.class);
        OAuth2User principal = new DefaultOAuth2User(List.of(), Map.of("sub", "receptionist"), "sub");
        OAuth2AuthenticationToken auth = new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "keycloak");
        SecurityContextHolder.getContext().setAuthentication(auth);

        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER, "access-token-value", Instant.now(), Instant.now().plusSeconds(60));
        ClientRegistration registration = ClientRegistration.withRegistrationId("keycloak")
                .clientId("clinic-gateway")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://127.0.0.1:8080/login/oauth2/code/keycloak")
                .authorizationUri("http://127.0.0.1:8083/realms/clinic/protocol/openid-connect/auth")
                .tokenUri("http://127.0.0.1:8083/realms/clinic/protocol/openid-connect/token")
                .build();
        OAuth2AuthorizedClient client = new OAuth2AuthorizedClient(
                registration, principal.getName(), accessToken, null);
        when(manager.authorize(any(OAuth2AuthorizeRequest.class))).thenReturn(client);

        BearerTokenRelayInterceptor interceptor = new BearerTokenRelayInterceptor(manager);
        HttpRequest request = new MockClientHttpRequest();
        ClientHttpRequestExecution execution = (req, body) -> {
            assertThat(req.getHeaders().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer access-token-value");
            return null;
        };

        interceptor.intercept(request, new byte[0], execution);
    }

    @Test
    void failsClosedWhenTokenMissing() {
        OAuth2AuthorizedClientManager manager = mock(OAuth2AuthorizedClientManager.class);
        OAuth2User principal = new DefaultOAuth2User(List.of(), Map.of("sub", "receptionist"), "sub");
        OAuth2AuthenticationToken auth = new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "keycloak");
        SecurityContextHolder.getContext().setAuthentication(auth);
        when(manager.authorize(any(OAuth2AuthorizeRequest.class))).thenReturn(null);

        BearerTokenRelayInterceptor interceptor = new BearerTokenRelayInterceptor(manager);
        assertThatThrownBy(() -> interceptor.intercept(new MockClientHttpRequest(), new byte[0], (req, body) -> null))
                .isInstanceOf(BearerTokenUnavailableException.class);
    }
}