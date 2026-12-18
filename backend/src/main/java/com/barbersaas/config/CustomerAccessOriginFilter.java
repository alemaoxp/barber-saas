package com.barbersaas.config;

import com.barbersaas.customeraccess.service.CustomerAccessCookie;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.util.Arrays;

@Component
public class CustomerAccessOriginFilter extends OncePerRequestFilter {
    private final CorsConfiguration corsConfiguration;

    public CustomerAccessOriginFilter(@Value("${app.cors.allowed-origin-patterns}") String allowedOrigins) {
        this.corsConfiguration = new CorsConfiguration();
        this.corsConfiguration.setAllowedOriginPatterns(Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return isSafe(request.getMethod()) || !hasCustomerCookie(request.getCookies());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String origin = request.getHeader("Origin");
        if (origin == null || origin.isBlank()) {
            origin = originFromReferer(request.getHeader("Referer"));
        }
        if (origin == null || corsConfiguration.checkOrigin(origin) == null) {
            response.sendError(HttpStatus.FORBIDDEN.value());
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean isSafe(String method) {
        return HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method) || HttpMethod.OPTIONS.matches(method);
    }

    private boolean hasCustomerCookie(Cookie[] cookies) {
        return cookies != null && Arrays.stream(cookies)
                .anyMatch(cookie -> CustomerAccessCookie.NAME.equals(cookie.getName()));
    }

    private String originFromReferer(String referer) {
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(referer);
            return uri.getScheme() == null || uri.getAuthority() == null
                    ? null
                    : uri.getScheme() + "://" + uri.getAuthority();
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
