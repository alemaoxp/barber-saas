package com.barbersaas.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class AdminLoginHmacKeyTest {
    @Test
    void productionRequiresConfiguredHmacSecretOfAtLeast32Bytes() {
        AdminAuthProperties properties = new AdminAuthProperties();
        MockEnvironment production = new MockEnvironment();
        production.setActiveProfiles("prod");

        assertThrows(IllegalStateException.class, () -> new AdminLoginHmacKey(properties, production));
        properties.getRateLimit().setHmacSecret("short");
        assertThrows(IllegalStateException.class, () -> new AdminLoginHmacKey(properties, production));
        properties.getRateLimit().setHmacSecret("0123456789abcdef0123456789abcdef");
        assertDoesNotThrow(() -> new AdminLoginHmacKey(properties, production));
    }

    @Test
    void localFallbackIsRandomAndStoredKeyDoesNotContainRawEmailOrAddress() {
        AdminAuthProperties properties = new AdminAuthProperties();
        MockEnvironment local = new MockEnvironment();
        local.setActiveProfiles("local");
        AdminLoginHmacKey first = new AdminLoginHmacKey(properties, local);
        AdminLoginHmacKey second = new AdminLoginHmacKey(properties, local);

        String value = first.emailIpKey("admin@example.test", "192.0.2.5");
        assertEquals(64, value.length());
        assertFalse(value.contains("admin"));
        assertFalse(value.contains("192.0.2.5"));
        assertNotEquals(value, second.emailIpKey("admin@example.test", "192.0.2.5"));
        assertEquals(value, first.emailIpKey("admin@example.test", "192.0.2.5"));
    }

    @Test
    void publicAppointmentWindowsUseSeparateHmacKeysFromEachOtherAndLogin() {
        AdminAuthProperties properties = new AdminAuthProperties();
        properties.getRateLimit().setHmacSecret("0123456789abcdef0123456789abcdef");
        AdminLoginHmacKey key = new AdminLoginHmacKey(properties, new MockEnvironment());

        String tenMinuteKey = key.publicAppointmentIpKey("192.0.2.5", 10);
        String hourlyKey = key.publicAppointmentIpKey("192.0.2.5", 60);

        assertEquals(64, tenMinuteKey.length());
        assertFalse(tenMinuteKey.contains("192.0.2.5"));
        assertNotEquals(tenMinuteKey, hourlyKey);
        assertNotEquals(tenMinuteKey, key.ipKey("192.0.2.5"));
    }
}
