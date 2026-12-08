package ru.clinic.repairs.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.ReactiveOAuth2UserService;
import org.springframework.security.oauth2.client.web.server.WebSessionServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcReactiveOAuth2UserService;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.RedirectServerAuthenticationSuccessHandler;
import org.springframework.security.web.server.csrf.CookieServerCsrfTokenRepository;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.Set;

@Configuration
public class SecurityConfig {

    private static final Set<String> CLINIC_ROLES = Set.of(
            "ROLE_RECEPTIONIST", "ROLE_LEAD", "ROLE_TECHNICIAN", "ROLE_ADMIN");

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityWebFilterChain management(ServerHttpSecurity http, @Value("${management.server.port}") int managementPort) {
        return http
                .securityMatcher(exchange -> {
                    if (exchange.getRequest().getLocalAddress() == null) {
                        return ServerWebExchangeMatcher.MatchResult.notMatch();
                    }
                    int port = exchange.getRequest().getLocalAddress().getPort();
                    return port == managementPort
                            ? ServerWebExchangeMatcher.MatchResult.match()
                            : ServerWebExchangeMatcher.MatchResult.notMatch();
                })
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(auth -> auth.anyExchange().permitAll())
                .build();
    }

    @Bean
    ServerOAuth2AuthorizedClientRepository authorizedClientsInWebSession() {
        return new WebSessionServerOAuth2AuthorizedClientRepository();
    }

    @Bean
    ReactiveOAuth2UserService<OidcUserRequest, OidcUser> oidcUserService(JwtDecoder gatewayAccessTokenDecoder) {
        OidcReactiveOAuth2UserService delegate = new OidcReactiveOAuth2UserService();
        return userRequest -> delegate.loadUser(userRequest).map(user -> {
            Set<GrantedAuthority> authorities = new LinkedHashSet<>(user.getAuthorities());
            OAuth2AccessToken accessToken = userRequest.getAccessToken();
            if (accessToken != null && accessToken.getTokenValue() != null && !accessToken.getTokenValue().isBlank()) {
                try {
                    Jwt jwt = gatewayAccessTokenDecoder.decode(accessToken.getTokenValue());
                    authorities.addAll(ClinicRealmRoles.fromClaims(jwt.getClaims()));
                } catch (JwtException ex) {
                    throw new OAuth2AuthenticationException("Не удалось разобрать access token");
                }
            }
            return new DefaultOidcUser(authorities, user.getIdToken(), user.getUserInfo(), "preferred_username");
        });
    }

    @Bean
    SecurityWebFilterChain security(
            ServerHttpSecurity http,
            ServerOAuth2AuthorizationRequestResolver authorizationRequestResolver) {
        RedirectServerAuthenticationSuccessHandler successHandler =
                new RedirectServerAuthenticationSuccessHandler("/");

        return http
                .csrf(csrf -> csrf.csrfTokenRepository(CookieServerCsrfTokenRepository.withHttpOnlyFalse()))
                .authorizeExchange(auth -> auth
                        .pathMatchers(HttpMethod.GET, "/", "/index.html", "/favicon.ico").permitAll()
                        .pathMatchers("/livez", "/readyz").permitAll()
                        .pathMatchers(HttpMethod.GET, "/api/csrf").permitAll()
                        .pathMatchers("/oauth2/**", "/login/oauth2/**").permitAll()
                        .pathMatchers("/api/**").authenticated()
                        .anyExchange().denyAll())
                .oauth2Login(oauth2 -> oauth2
                        .authorizationRequestResolver(authorizationRequestResolver)
                        .authenticationSuccessHandler((webFilterExchange, authentication) -> {
                            boolean hasClinicRole = authentication.getAuthorities().stream()
                                    .map(GrantedAuthority::getAuthority)
                                    .anyMatch(CLINIC_ROLES::contains);
                            if (!hasClinicRole) {
                                return webFilterExchange.getExchange().getSession()
                                        .flatMap(org.springframework.web.server.WebSession::invalidate)
                                        .then(Mono.fromRunnable(() -> {
                                            var response = webFilterExchange.getExchange().getResponse();
                                            response.setStatusCode(HttpStatus.FOUND);
                                            response.getHeaders().setLocation(URI.create("/?login=no_roles"));
                                        }));
                            }
                            return successHandler.onAuthenticationSuccess(webFilterExchange, authentication);
                        })
                        )
                .oauth2Client(org.springframework.security.config.Customizer.withDefaults())
                .logout(logout -> logout
                        .requiresLogout(ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/api/logout"))
                        .logoutHandler((exchange, authentication) -> exchange.getExchange().getSession()
                                .flatMap(org.springframework.web.server.WebSession::invalidate))
                        .logoutSuccessHandler((exchange, authentication) -> {
                            exchange.getExchange().getResponse().setStatusCode(HttpStatus.NO_CONTENT);
                            return exchange.getExchange().getResponse().setComplete();
                        }))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((exchange, ex) -> {
                            if (exchange.getRequest().getPath().value().startsWith("/api/")) {
                                return ReactiveSecurityResponses.write(exchange, 401, "UNAUTHORIZED", "Нужно войти");
                            }
                            exchange.getResponse().setStatusCode(HttpStatus.FOUND);
                            exchange.getResponse().getHeaders()
                                    .setLocation(URI.create("/oauth2/authorization/keycloak"));
                            return exchange.getResponse().setComplete();
                        })
                        .accessDeniedHandler((exchange, denied) -> ReactiveSecurityResponses.write(
                                exchange, 403, "FORBIDDEN", "Недостаточно прав или нет ключа CSRF")))
                .build();
    }
}