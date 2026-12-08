package ru.clinic.repairs.gateway.api;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.server.csrf.CsrfToken;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SessionControllerTest {

    @Test
    void csrfReadsTokenFromExchangeAttribute() {
        CsrfToken token = mock(CsrfToken.class);
        when(token.getHeaderName()).thenReturn("X-CSRF-TOKEN");
        when(token.getParameterName()).thenReturn("_csrf");
        when(token.getToken()).thenReturn("example-token");

        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/csrf").build());
        exchange.getAttributes().put(CsrfToken.class.getName(), reactor.core.publisher.Mono.just(token));

        Map<String, String> body = new SessionController(null).csrf(exchange).block();

        assertThat(body).containsEntry("headerName", "X-CSRF-TOKEN")
                .containsEntry("parameterName", "_csrf")
                .containsEntry("token", "example-token");
    }

    @Test
    void meReturnsReadableOidcUsername() {
        Authentication authentication = mock(Authentication.class);
        OidcUser user = mock(OidcUser.class);
        when(authentication.getPrincipal()).thenReturn(user);
        when(user.getPreferredUsername()).thenReturn("receptionist");

        Map<String, String> body = new SessionController(null).me(authentication).block();

        assertThat(body).containsEntry("username", "receptionist");
    }
}