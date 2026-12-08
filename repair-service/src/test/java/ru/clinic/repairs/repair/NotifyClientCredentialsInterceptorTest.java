package ru.clinic.repairs.repair;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import ru.clinic.repairs.repair.config.NotifyClientCredentialsInterceptor;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NotifyClientCredentialsInterceptorTest {

    @Test
    void addsClientCredentialsBearer() throws Exception {
        OAuth2AuthorizedClientManager manager = mock(OAuth2AuthorizedClientManager.class);
        ClientRegistration registration = ClientRegistration.withRegistrationId("clinic-notify")
                .clientId("clinic-notify")
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenUri("http://127.0.0.1:8085/realms/clinic/protocol/openid-connect/token")
                .build();
        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER, "machine-token", Instant.now(), Instant.now().plusSeconds(60));
        OAuth2AuthorizedClient client = new OAuth2AuthorizedClient(registration, "repair-service", accessToken);
        when(manager.authorize(any(OAuth2AuthorizeRequest.class))).thenReturn(client);

        NotifyClientCredentialsInterceptor interceptor = new NotifyClientCredentialsInterceptor(manager);
        HttpRequest request = new MockClientHttpRequest();
        ClientHttpRequestExecution execution = (req, body) -> {
            assertEquals("Bearer machine-token", req.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            return null;
        };
        interceptor.intercept(request, new byte[0], execution);
    }
}