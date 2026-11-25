package ru.clinic.repairs.repair.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import ru.clinic.repairs.common.SecurityResponses;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Set;

/**
 * Сервис заявок не верит браузеру. Его зовёт только дверь,
 * и дверь сама называет сотрудника и роль.
 */
public final class ServiceTokenFilter extends OncePerRequestFilter {

    private static final Set<String> ROLES = Set.of("RECEPTIONIST", "LEAD", "TECHNICIAN", "ADMIN");

    private final RepairProperties properties;

    public ServiceTokenFilter(RepairProperties properties) {
        this.properties = properties;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if ("/livez".equals(path) || "/readyz".equals(path) || path.startsWith("/actuator")) {
            filterChain.doFilter(request, response);
            return;
        }
        String header = request.getHeader("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring("Bearer ".length()).trim() : "";
        byte[] expected = properties.serviceToken().getBytes(StandardCharsets.UTF_8);
        byte[] actual = token.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            SecurityResponses.write(response, 401, "UNAUTHORIZED", "Нужен сервисный токен шлюза");
            return;
        }
        String actor = request.getHeader("X-Actor");
        String role = request.getHeader("X-Actor-Role");
        if (actor == null || actor.isBlank() || role == null || !ROLES.contains(role)) {
            SecurityResponses.write(response, 401, "UNAUTHORIZED", "Нужны имя и роль сотрудника");
            return;
        }
        var authentication = new UsernamePasswordAuthenticationToken(
                actor.trim(), null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        try {
            filterChain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
