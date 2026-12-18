package com.barbersaas.appointments.controller;

import com.barbersaas.appointments.service.PublicAppointmentRateLimiter;
import com.barbersaas.auth.AdminLoginRateLimitExceededException;
import com.barbersaas.auth.AdminLoginRateLimitStorageException;
import com.barbersaas.config.ClientIpResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;

@Component
public class PublicAppointmentRateLimitFilter extends OncePerRequestFilter {
    private static final String APPOINTMENT_CREATE_PATH = "/api/public/appointments";

    private final PublicAppointmentRateLimiter limiter;
    private final ClientIpResolver clientIpResolver;
    private final ObjectMapper objectMapper;

    public PublicAppointmentRateLimitFilter(PublicAppointmentRateLimiter limiter, ClientIpResolver clientIpResolver,
                                            ObjectMapper objectMapper) {
        this.limiter = limiter;
        this.clientIpResolver = clientIpResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        if (servletPath == null || servletPath.isEmpty()) {
            String requestUri = request.getRequestURI();
            String contextPath = request.getContextPath();
            servletPath = contextPath != null && requestUri.startsWith(contextPath)
                    ? requestUri.substring(contextPath.length()) : requestUri;
        }
        return !"POST".equalsIgnoreCase(request.getMethod())
                || !APPOINTMENT_CREATE_PATH.equals(servletPath);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            limiter.consumeAttempt(clientIpResolver.resolve(request));
            filterChain.doFilter(request, response);
        } catch (AdminLoginRateLimitExceededException exception) {
            writeFailure(response, HttpStatus.TOO_MANY_REQUESTS.value(),
                    exception.getRetryAfterSeconds(), "Muitas tentativas. Aguarde antes de tentar novamente.");
        } catch (AdminLoginRateLimitStorageException exception) {
            writeFailure(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, null,
                    "Serviço temporariamente indisponível.");
        }
    }

    private void writeFailure(HttpServletResponse response, int status, Integer retryAfter, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        if (retryAfter != null) response.setHeader(HttpHeaders.RETRY_AFTER, Integer.toString(retryAfter));
        objectMapper.writeValue(response.getOutputStream(), Map.of("status", status, "error", message));
    }
}
