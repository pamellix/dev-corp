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
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.client.RestClient;
import ru.clinic.repairs.common.CorrelationInterceptor;
import ru.clinic.repairs.common.RequestCorrelationFilter;
import ru.clinic.repairs.common.SecurityResponses;

@Configuration
@EnableConfigurationProperties(GatewayProperties.class)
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
        http
                .csrf(csrf -> csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/livez", "/readyz").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/login").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, ex) ->
                                SecurityResponses.write(response, 401, "UNAUTHORIZED", "Нужно войти"))
                        .accessDeniedHandler((request, response, ex) ->
                                SecurityResponses.write(response, 403, "FORBIDDEN", "Недостаточно прав или нет ключа CSRF")))
                .sessionManagement(session -> session.sessionFixation().migrateSession());
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService users(PasswordEncoder encoder) {
        return new InMemoryUserDetailsManager(
                user(encoder, "receptionist", "desk123", "RECEPTIONIST"),
                user(encoder, "lead", "lead123", "LEAD"),
                user(encoder, "technician", "tech123", "TECHNICIAN"),
                user(encoder, "admin", "admin123", "ADMIN"));
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    FilterRegistrationBean<RequestCorrelationFilter> correlationFilter() {
        FilterRegistrationBean<RequestCorrelationFilter> bean =
                new FilterRegistrationBean<>(new RequestCorrelationFilter());
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }

    @Bean
    RestClient repairRestClient(GatewayProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.connectTimeout());
        factory.setReadTimeout(properties.readTimeout());
        return RestClient.builder()
                .baseUrl(properties.repairUrl())
                .requestFactory(factory)
                .requestInterceptor(new CorrelationInterceptor())
                .build();
    }

    private static org.springframework.security.core.userdetails.UserDetails user(
            PasswordEncoder encoder, String name, String password, String role) {
        return User.withUsername(name).password(encoder.encode(password)).roles(role).build();
    }
}
