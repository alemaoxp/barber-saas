package com.barbersaas.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Arrays;
import java.util.List;

/** Rejects wildcard or non-HTTPS CORS entries in the production profile. */
@Component
@Profile("prod")
public class ProductionCorsOriginValidator {

    public ProductionCorsOriginValidator(
            @Value("${app.cors.allowed-origin-patterns}") String configuredOrigins) {
        validate(configuredOrigins);
    }

    static List<String> validate(String configuredOrigins) {
        if (configuredOrigins == null || configuredOrigins.isBlank()) {
            throw new IllegalArgumentException("Produção exige origens CORS HTTPS explícitas.");
        }

        List<String> origins = Arrays.stream(configuredOrigins.split(",", -1))
                .map(String::trim)
                .toList();
        if (origins.isEmpty() || origins.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Produção exige origens CORS HTTPS explícitas.");
        }

        for (String origin : origins) {
            if (origin.contains("*")) {
                throw new IllegalArgumentException("Produção não permite padrões CORS com curingas.");
            }
            URI uri;
            try {
                uri = URI.create(origin);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("Produção exige origens CORS HTTPS válidas.");
            }
            String path = uri.getRawPath();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || (path != null && !path.isEmpty())
                    || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                throw new IllegalArgumentException("Produção exige origens CORS HTTPS sem caminho.");
            }
        }
        return List.copyOf(origins);
    }
}
