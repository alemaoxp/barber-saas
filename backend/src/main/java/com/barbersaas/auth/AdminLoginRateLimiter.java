package com.barbersaas.auth;

import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.OptionalInt;

@Service
public class AdminLoginRateLimiter {
    private final AdminLoginRateLimitStore store;
    private final AdminLoginHmacKey hmacKey;
    private final AdminAuthProperties.LoginRateLimit config;

    public AdminLoginRateLimiter(AdminLoginRateLimitStore store, AdminLoginHmacKey hmacKey,
                                 AdminAuthProperties properties) {
        this.store = store;
        this.hmacKey = hmacKey;
        this.config = properties.getRateLimit();
        if (config.getIpMaxAttempts() < 1 || config.getWindowMinutes() < 1
                || config.getPairFailureThreshold() < 1 || config.getInitialCooldownSeconds() < 1
                || config.getMaxCooldownSeconds() < config.getInitialCooldownSeconds()) {
            throw new IllegalStateException("A configuração de rate limit de login é inválida.");
        }
    }

    public void consumeIpAttempt(String remoteAddress) {
        try {
            AdminLoginRateLimitStore.IpAttempt attempt = store.recordIpAttempt(
                    hmacKey.ipKey(remoteAddress), config.getWindowMinutes(), config.getIpMaxAttempts() + 1);
            if (attempt.count() > config.getIpMaxAttempts()) {
                throw new AdminLoginRateLimitExceededException(attempt.retryAfterSeconds());
            }
        } catch (AdminLoginRateLimitExceededException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new AdminLoginRateLimitStorageException(exception);
        }
    }

    public void ensurePairNotCoolingDown(String email, String remoteAddress) {
        try {
            OptionalInt seconds = store.activePairCooldownSeconds(pairKey(email, remoteAddress));
            if (seconds.isPresent()) {
                throw new AdminLoginRateLimitExceededException(seconds.getAsInt());
            }
        } catch (AdminLoginRateLimitExceededException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new AdminLoginRateLimitStorageException(exception);
        }
    }

    public void recordFailure(String email, String remoteAddress) {
        try {
            store.recordPairFailure(pairKey(email, remoteAddress), config.getWindowMinutes(),
                    config.getPairFailureThreshold(), config.getInitialCooldownSeconds(),
                    config.getMaxCooldownSeconds());
        } catch (RuntimeException exception) {
            throw new AdminLoginRateLimitStorageException(exception);
        }
    }

    public void recordSuccess(String email, String remoteAddress) {
        try {
            store.clearPairFailures(pairKey(email, remoteAddress));
        } catch (RuntimeException exception) {
            throw new AdminLoginRateLimitStorageException(exception);
        }
    }

    private String pairKey(String email, String remoteAddress) {
        if (email == null) throw new IllegalArgumentException("E-mail inválido.");
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return hmacKey.emailIpKey(normalized, remoteAddress);
    }
}
