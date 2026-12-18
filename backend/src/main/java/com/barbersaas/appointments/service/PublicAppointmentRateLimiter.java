package com.barbersaas.appointments.service;

import com.barbersaas.auth.AdminLoginHmacKey;
import com.barbersaas.auth.AdminLoginRateLimitExceededException;
import com.barbersaas.auth.AdminLoginRateLimitStorageException;
import com.barbersaas.auth.AdminLoginRateLimitStore;
import org.springframework.stereotype.Service;

@Service
public class PublicAppointmentRateLimiter {
    private static final int SHORT_WINDOW_MINUTES = 10;
    private static final int SHORT_WINDOW_MAX_ATTEMPTS = 20;
    private static final int HOURLY_WINDOW_MINUTES = 60;
    private static final int HOURLY_WINDOW_MAX_ATTEMPTS = 40;

    private final AdminLoginRateLimitStore store;
    private final AdminLoginHmacKey hmacKey;

    public PublicAppointmentRateLimiter(AdminLoginRateLimitStore store, AdminLoginHmacKey hmacKey) {
        this.store = store;
        this.hmacKey = hmacKey;
    }

    public void consumeAttempt(String remoteAddress) {
        try {
            AdminLoginRateLimitStore.IpAttempt shortWindow = store.recordIpAttempt(
                    hmacKey.publicAppointmentIpKey(remoteAddress, SHORT_WINDOW_MINUTES),
                    SHORT_WINDOW_MINUTES, SHORT_WINDOW_MAX_ATTEMPTS + 1);
            AdminLoginRateLimitStore.IpAttempt hourlyWindow = store.recordIpAttempt(
                    hmacKey.publicAppointmentIpKey(remoteAddress, HOURLY_WINDOW_MINUTES),
                    HOURLY_WINDOW_MINUTES, HOURLY_WINDOW_MAX_ATTEMPTS + 1);

            int retryAfter = 0;
            if (shortWindow.count() > SHORT_WINDOW_MAX_ATTEMPTS) {
                retryAfter = shortWindow.retryAfterSeconds();
            }
            if (hourlyWindow.count() > HOURLY_WINDOW_MAX_ATTEMPTS) {
                retryAfter = Math.max(retryAfter, hourlyWindow.retryAfterSeconds());
            }
            if (retryAfter > 0) throw new AdminLoginRateLimitExceededException(retryAfter);
        } catch (AdminLoginRateLimitExceededException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new AdminLoginRateLimitStorageException(exception);
        }
    }
}
