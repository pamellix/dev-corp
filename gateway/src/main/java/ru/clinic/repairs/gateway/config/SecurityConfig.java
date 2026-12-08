package ru.clinic.repairs.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.client.RestClient;
import ru.clinic.repairs.common.CorrelationInterceptor;
import ru.clinic.repairs.common.RequestCorrelationFilter;
import ru.clinic.repairs.common.TraceExport;
import ru.clinic.repairs.common.SecurityResponses;

import java.util.LinkedHashSet;
import java.util.Set;

@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties(GatewayProperties.class)
public class SecurityConfig {

    private static final Set<String> CLINIC_ROLES = Set.of(
            "ROLE_RECEPTIONIST", "ROLE_LEAD", "ROLE_TECHNICIAN", "ROLE_ADMIN");

    @Bean
    @Order(0)
    SecurityFilterChain management(HttpSecurity http, @Value("${management.server.port}") int managementPort)
            throws Exception {
        http.securityMatcher(request -> request.getLocalPort() == managementPort)
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    SecurityFilterChain security(
            HttpSecurity http,
            OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService,
            OAuth2AuthorizationRequestResolver authorizationRequestResolver)
            throws Exception {
        LoginUrlAuthenticationEntryPoint browserLogin =
                new LoginUrlAuthenticationEntryPoint("/oauth2/authorization/keycloak");
        org.springframework.security.web.AuthenticationEntryPoint entryPoint = (request, response, ex) -> {
            if (request.getRequestURI().startsWith("/api/")) {
                SecurityResponses.write(response, 401, "UNAUTHORIZED", "Нужно войти");
                return;
            }
            browserLogin.commence(request, response, ex);
        };

        http
                .csrf(csrf -> csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/favicon.ico").permitAll()
                        .requestMatchers("/livez", "/readyz").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/csrf").permitAll()
                        .requestMatchers("/oauth2/**", "/login/oauth2/**").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .oauth2Login(oauth2 -> oauth2
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestResolver(authorizationRequestResolver))
                        .userInfoEndpoint(userInfo -> userInfo.oidcUserService(oidcUserService))
                        .successHandler((request, response, authentication) -> {
                            boolean hasClinicRole = authentication.getAuthorities().stream()
                                    .map(GrantedAuthority::getAuthority)
                                    .anyMatch(CLINIC_ROLES::contains);
                            if (!hasClinicRole) {
                                request.getSession().invalidate();
                                response.sendRedirect("/?login=no_roles");
                                return;
                            }
                            new SimpleUrlAuthenticationSuccessHandler("/").onAuthenticationSuccess(
                                    request, response, authentication);
                        }))
                .logout(logout -> logout
                        .logoutRequestMatcher(PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/api/logout"))
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204))
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies("SESSION"))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler((request, response, ex) ->
                                SecurityResponses.write(response, 403, "FORBIDDEN",
                                        "Недостаточно прав или нет ключа CSRF")))
                .sessionManagement(session -> session.sessionFixation().migrateSession());
        return http.build();
    }

    @Bean
    OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService(JwtDecoder gatewayAccessTokenDecoder) {
        OidcUserService delegate = new OidcUserService();
        return request -> {
            OidcUser user = delegate.loadUser(request);
            Set<GrantedAuthority> authorities = new LinkedHashSet<>(user.getAuthorities());
            OAuth2AccessToken accessToken = request.getAccessToken();
            if (accessToken != null && accessToken.getTokenValue() != null && !accessToken.getTokenValue().isBlank()) {
                try {
                    Jwt jwt = gatewayAccessTokenDecoder.decode(accessToken.getTokenValue());
                    authorities.addAll(ClinicRealmRoles.fromClaims(jwt.getClaims()));
                } catch (JwtException ex) {
                    throw new OAuth2AuthenticationException("Не удалось разобрать access token");
                }
            }
            return new DefaultOidcUser(authorities, user.getIdToken(), user.getUserInfo(), "preferred_username");
        };
    }

    @Bean
    FilterRegistrationBean<RequestCorrelationFilter> correlationFilter(
            @Value("${spring.application.name:gateway}") String serviceName,
            @Value("${clinic.otlp-traces-endpoint:}") String tracesEndpoint) {
        TraceExport.install(serviceName, tracesEndpoint);
        FilterRegistrationBean<RequestCorrelationFilter> bean =
                new FilterRegistrationBean<>(new RequestCorrelationFilter());
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }

    @Bean
    RestClient repairRestClient(GatewayProperties properties, OAuth2AuthorizedClientManager authorizedClientManager) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.connectTimeout());
        factory.setReadTimeout(properties.readTimeout());
        return RestClient.builder()
                .baseUrl(properties.repairUrl())
                .requestFactory(factory)
                .requestInterceptor(new CorrelationInterceptor())
                .requestInterceptor(new BearerTokenRelayInterceptor(authorizedClientManager))
                .build();
    }

}