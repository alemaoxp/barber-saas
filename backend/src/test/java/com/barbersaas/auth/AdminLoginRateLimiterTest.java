package com.barbersaas.auth;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminLoginRateLimiterTest {
    @Test
    void storageFailureFailsClosedAsServiceUnavailableFailure() {
        AdminLoginRateLimitStore store = mock(AdminLoginRateLimitStore.class);
        when(store.recordIpAttempt(anyString(), anyInt(), anyInt()))
                .thenThrow(new DataAccessResourceFailureException("isolated database failure"));
        AdminAuthProperties properties = new AdminAuthProperties();
        AdminLoginRateLimiter limiter = new AdminLoginRateLimiter(store,
                new AdminLoginHmacKey(properties, new MockEnvironment()), properties);

        assertThrows(AdminLoginRateLimitStorageException.class, () -> limiter.consumeIpAttempt("127.0.0.1"));
    }
}
