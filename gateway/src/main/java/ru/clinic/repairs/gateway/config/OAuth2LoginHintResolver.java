package ru.clinic.repairs.gateway.config;

import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.DefaultServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
class OAuth2LoginHintResolver implements ServerOAuth2AuthorizationRequestResolver {

    private final DefaultServerOAuth2AuthorizationRequestResolver delegate;

    OAuth2LoginHintResolver(ReactiveClientRegistrationRepository registrations) {
        this.delegate = new DefaultServerOAuth2AuthorizationRequestResolver(registrations);
    }

    @Override
    public Mono<OAuth2AuthorizationRequest> resolve(ServerWebExchange exchange) {
        return delegate.resolve(exchange).map(request -> withHint(exchange, request));
    }

    @Override
    public Mono<OAuth2AuthorizationRequest> resolve(ServerWebExchange exchange, String clientRegistrationId) {
        return delegate.resolve(exchange, clientRegistrationId).map(request -> withHint(exchange, request));
    }

    private static OAuth2AuthorizationRequest withHint(ServerWebExchange exchange, OAuth2AuthorizationRequest request) {
        if (request == null) {
            return null;
        }
        String hint = exchange.getRequest().getQueryParams().getFirst("login_hint");
        if (hint == null || hint.isBlank()) {
            return request;
        }
        return OAuth2AuthorizationRequest.from(request)
                .additionalParameters(params -> params.put("login_hint", hint.trim()))
                .build();
    }
}