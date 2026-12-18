package com.barbersaas.push;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = "push.reminders.scheduler-enabled=false")
@ActiveProfiles("local")
class ReminderConsentMigrationIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void reminderConsentExistsAndDefaultsToOptOut() {
        String defaultValue = jdbc.queryForObject("""
                SELECT column_default
                FROM information_schema.columns
                WHERE table_schema = current_schema()
                  AND table_name = 'customer_access_session_appointments'
                  AND column_name = 'reminders_enabled'
                """, String.class);

        assertEquals("false", defaultValue);
    }
}
