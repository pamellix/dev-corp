package ru.clinic.repairs.common;

import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class SecurityResponses {

    private SecurityResponses() {
    }

    public static void write(HttpServletResponse response, int status, String code, String message) throws IOException {
        String requestId = MDC.get("requestId");
        if (requestId == null || requestId.isBlank()) {
            String header = response.getHeader(RequestIds.HEADER);
            requestId = header == null ? "" : header;
        }
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + code
                + "\",\"message\":\"" + message
                + "\",\"requestId\":\"" + requestId + "\"}");
    }
}
