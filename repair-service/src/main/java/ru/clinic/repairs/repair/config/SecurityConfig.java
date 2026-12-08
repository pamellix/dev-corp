package ru.clinic.repairs.repair.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.SecurityFilterChain;
import ru.clinic.repairs.common.CorrelationInterceptor;
import ru.clinic.repairs.common.RequestCorrelationFilter;
import ru.clinic.repairs.common.TraceExport;
import ru.clinic.repairs.common.SecurityResponses;

@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties({RepairProperties.class, ResilienceProperties.class})
public class SecurityConfig {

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
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter =
                RealmRolesJwtConverter.humanRolesConverter();
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/livez", "/readyz", "/actuator/**").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, ex) ->
                                SecurityResponses.write(response, 401, "UNAUTHORIZED", "Нужен Bearer JWT Keycloak"))
                        .accessDeniedHandler((request, response, ex) ->
                                SecurityResponses.write(response, 403, "FORBIDDEN", "Этой роли нельзя выполнять такое действие")))
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)));
        return http.build();
    }

    @Bean
    FilterRegistrationBean<RequestCorrelationFilter> correlationFilter(
            @Value("${spring.application.name:repair-service}") String serviceName,
            @Value("${clinic.otlp-traces-endpoint:}") String tracesEndpoint) {
        TraceExport.install(serviceName, tracesEndpoint);
        FilterRegistrationBean<RequestCorrelationFilter> bean =
                new FilterRegistrationBean<>(new RequestCorrelationFilter());
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }

    @Bean
    org.springframework.web.client.RestClient notifyRestClient(
            RepairProperties properties, OAuth2AuthorizedClientManager notifyAuthorizedClientManager) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.connectTimeout());
        factory.setReadTimeout(properties.readTimeout());
        return org.springframework.web.client.RestClient.builder()
                .baseUrl(properties.notifyUrl())
                .requestFactory(factory)
                .requestInterceptor(new CorrelationInterceptor())
                .requestInterceptor(new NotifyClientCredentialsInterceptor(notifyAuthorizedClientManager))
                .build();
    }
}