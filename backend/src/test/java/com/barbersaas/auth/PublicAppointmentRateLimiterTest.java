package com.barbersaas.auth;

import com.barbersaas.appointments.service.PublicAppointmentRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PublicAppointmentRateLimiterTest {
    private static final String ADDRESS = "192.0.2.40";

    @Test
    void recordsBothWindowsBeforeRejectingAnExceededShortWindow() {
        AdminLoginRateLimitStore store = mock(AdminLoginRateLimitStore.class);
        AdminLoginHmacKey key = mock(AdminLoginHmacKey.class);
        when(key.publicAppointmentIpKey(ADDRESS, 10)).thenReturn("short-window-hash");
        when(key.publicAppointmentIpKey(ADDRESS, 60)).thenReturn("hour-window-hash");
        when(store.recordIpAttempt("short-window-hash", 10, 21))
                .thenReturn(new AdminLoginRateLimitStore.IpAttempt(21, 120));
        when(store.recordIpAttempt("hour-window-hash", 60, 41))
                .thenReturn(new AdminLoginRateLimitStore.IpAttempt(21, 1200));

        PublicAppointmentRateLimiter limiter = new PublicAppointmentRateLimiter(store, key);

        AdminLoginRateLimitExceededException rejected = assertThrows(
                AdminLoginRateLimitExceededException.class, () -> limiter.consumeAttempt(ADDRESS));

        assertEquals(120, rejected.getRetryAfterSeconds());
        verify(store).recordIpAttempt("short-window-hash", 10, 21);
        verify(store).recordIpAttempt("hour-window-hash", 60, 41);
    }

    @Test
    void hourlyLimitUsesLongestRetryAfterWhenShortWindowIsStillAllowed() {
        AdminLoginRateLimitStore store = mock(AdminLoginRateLimitStore.class);
        AdminLoginHmacKey key = mock(AdminLoginHmacKey.class);
        when(key.publicAppointmentIpKey(ADDRESS, 10)).thenReturn("short-window-hash");
        when(key.publicAppointmentIpKey(ADDRESS, 60)).thenReturn("hour-window-hash");
        when(store.recordIpAttempt("short-window-hash", 10, 21))
                .thenReturn(new AdminLoginRateLimitStore.IpAttempt(20, 240));
        when(store.recordIpAttempt("hour-window-hash", 60, 41))
                .thenReturn(new AdminLoginRateLimitStore.IpAttempt(41, 2100));

        PublicAppointmentRateLimiter limiter = new PublicAppointmentRateLimiter(store, key);

        AdminLoginRateLimitExceededException rejected = assertThrows(
                AdminLoginRateLimitExceededException.class, () -> limiter.consumeAttempt(ADDRESS));

        assertEquals(2100, rejected.getRetryAfterSeconds());
    }

    @Test
    void storageFailureFailsClosedAsServiceUnavailableFailure() {
        AdminLoginRateLimitStore store = mock(AdminLoginRateLimitStore.class);
        AdminLoginHmacKey key = mock(AdminLoginHmacKey.class);
        when(key.publicAppointmentIpKey(ADDRESS, 10)).thenReturn("short-window-hash");
        when(store.recordIpAttempt("short-window-hash", 10, 21))
                .thenThrow(new DataAccessResourceFailureException("isolated database failure"));

        PublicAppointmentRateLimiter limiter = new PublicAppointmentRateLimiter(store, key);

        assertThrows(AdminLoginRateLimitStorageException.class, () -> limiter.consumeAttempt(ADDRESS));
    }
}
