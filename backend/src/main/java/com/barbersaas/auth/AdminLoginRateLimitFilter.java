package com.barbersaas.auth;

import com.barbersaas.config.ClientIpResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;

@Component
public class AdminLoginRateLimitFilter extends OncePerRequestFilter {
    private final AdminLoginRateLimiter limiter;
    private final ClientIpResolver clientIpResolver;
    private final ObjectMapper objectMapper;

    public AdminLoginRateLimitFilter(AdminLoginRateLimiter limiter, ClientIpResolver clientIpResolver,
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
            servletPath = requestUri.substring(contextPath == null ? 0 : contextPath.length());
        }
        return !"POST".equalsIgnoreCase(request.getMethod())
                || !"/api/auth/login".equals(servletPath);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            limiter.consumeIpAttempt(clientIpResolver.resolve(request));
            filterChain.doFilter(request, response);
        } catch (AdminLoginRateLimitExceededException exception) {
            writeFailure(response, org.springframework.http.HttpStatus.TOO_MANY_REQUESTS.value(),
                    exception.getRetryAfterSeconds(), "Muitas tentativas. Aguarde antes de tentar novamente.");
        } catch (AdminLoginRateLimitStorageException exception) {
            writeFailure(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, null,
                    "O serviço de autenticação está temporariamente indisponível.");
        }
    }

    private void writeFailure(HttpServletResponse response, int status, Integer retryAfter, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        if (retryAfter != null) response.setHeader("Retry-After", Integer.toString(retryAfter));
        objectMapper.writeValue(response.getOutputStream(), Map.of("status", status, "error", message));
    }
}
