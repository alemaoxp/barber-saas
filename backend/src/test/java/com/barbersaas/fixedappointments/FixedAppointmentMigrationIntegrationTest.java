package com.barbersaas.fixedappointments;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("prod")
class FixedAppointmentMigrationIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void v7AddsMonthlyWeekdayRuleAndPreservesExistingSeriesAndAppointments() {
        String schema = "fixed_appointments_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway baseline = Flyway.configure().dataSource(dataSource)
                    .schemas(schema).defaultSchema(schema).target("5").load();
            baseline.migrate();

            UUID shopId = UUID.randomUUID();
            UUID barberId = UUID.randomUUID();
            UUID customerId = UUID.randomUUID();
            UUID serviceId = UUID.randomUUID();
            UUID scheduleId = UUID.randomUUID();
            UUID appointmentId = UUID.randomUUID();
            LocalDateTime bookedAt = LocalDateTime.of(2026, 11, 2, 10, 0);

            jdbc.update("INSERT INTO " + schema + ".barbershops (id, name, active) VALUES (?, ?, true)",
                    shopId, "Migration fixture");
            jdbc.update("INSERT INTO " + schema + ".barbers (id,name,email,phone,active,barbershop_id) "
                            + "VALUES (?, ?, ?, ?, true, ?)",
                    barberId, "Test barber", barberId + "@example.test", "551100000001", shopId);
            jdbc.update("INSERT INTO " + schema + ".customers (id,name,phone,active,barbershop_id) "
                            + "VALUES (?, ?, ?, true, ?)",
                    customerId, "Fixed test customer", "551100000002", shopId);
            jdbc.update("INSERT INTO " + schema + ".services (id,name,duration_minutes,price,active,barbershop_id) "
                            + "VALUES (?, ?, 30, 40, true, ?)",
                    serviceId, "Cut", shopId);
            jdbc.update("INSERT INTO " + schema + ".barber_schedules "
                            + "(id,barber_id,max_booking_days,default_break_minutes) VALUES (?, ?, 90, 5)",
                    scheduleId, barberId);
            jdbc.update("INSERT INTO " + schema + ".appointments "
                            + "(id,customer_id,barber_id,total_price,appointment_date_time,status,created_at,cancel_token) "
                            + "VALUES (?, ?, ?, 40, ?, 'SCHEDULED', ?, ?)",
                    appointmentId, customerId, barberId, bookedAt, bookedAt.minusDays(2), "migration-" + appointmentId);
            jdbc.update("INSERT INTO " + schema + ".appointment_services (appointment_id,service_id) VALUES (?, ?)",
                    appointmentId, serviceId);

            Flyway throughV6 = Flyway.configure().dataSource(dataSource)
                    .schemas(schema).defaultSchema(schema).target("6").load();
            assertEquals(1, throughV6.migrate().migrationsExecuted);

            assertEquals(schema + ".fixed_appointment_series", jdbc.queryForObject(
                    "SELECT to_regclass(?)", String.class, schema + ".fixed_appointment_series"));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM " + schema + ".appointments WHERE id = ?", Integer.class, appointmentId));
            assertEquals(bookedAt, jdbc.queryForObject("SELECT appointment_date_time FROM " + schema + ".appointments WHERE id = ?", LocalDateTime.class, appointmentId));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM " + schema + ".appointment_services WHERE appointment_id = ?", Integer.class, appointmentId));
            assertEquals("Fixed test customer", jdbc.queryForObject("SELECT name FROM " + schema + ".customers WHERE id = ?", String.class, customerId));
            assertEquals(schema + ".fixed_appointment_series_services", jdbc.queryForObject(
                    "SELECT to_regclass(?)", String.class, schema + ".fixed_appointment_series_services"));
            assertEquals(schema + ".fixed_appointment_occurrence_exceptions", jdbc.queryForObject(
                    "SELECT to_regclass(?)", String.class, schema + ".fixed_appointment_occurrence_exceptions"));
            assertEquals(schema + ".fixed_appointment_series_active_windows", jdbc.queryForObject(
                    "SELECT to_regclass(?)", String.class, schema + ".fixed_appointment_series_active_windows"));
            assertEquals(schema + ".fixed_appointment_series_rule_history", jdbc.queryForObject(
                    "SELECT to_regclass(?)", String.class, schema + ".fixed_appointment_series_rule_history"));
            assertNotNull(jdbc.queryForObject(
                    "SELECT constraint_name FROM information_schema.table_constraints "
                            + "WHERE table_schema = ? AND table_name = 'appointments' "
                            + "AND constraint_name = 'fk_appointments_fixed_series_scope'",
                    String.class, schema));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM " + schema + ".fixed_appointment_series", Integer.class));

            UUID legacySeriesId = UUID.randomUUID();
            jdbc.update("INSERT INTO " + schema + ".fixed_appointment_series "
                            + "(id,barbershop_id,customer_id,barber_id,recurrence,day_of_week,day_of_month,"
                            + "appointment_time,start_date,end_date,status,revision,created_at,updated_at) "
                            + "VALUES (?, ?, ?, ?, 'MONTHLY', NULL, 2, ?, ?, NULL, 'ACTIVE', 1, ?, ?)",
                    legacySeriesId, shopId, customerId, barberId, LocalTime.of(10, 0), bookedAt.toLocalDate(),
                    bookedAt.minusDays(2), bookedAt.minusDays(2));
            jdbc.update("UPDATE " + schema + ".appointments SET fixed_appointment_series_id = ?, "
                            + "fixed_original_occurrence_date = ? WHERE id = ?",
                    legacySeriesId, bookedAt.toLocalDate(), appointmentId);

            Flyway latest = Flyway.configure().dataSource(dataSource)
                    .schemas(schema).defaultSchema(schema).load();
            assertEquals(4, latest.migrate().migrationsExecuted);

            assertEquals(0, latest.migrate().migrationsExecuted);
            latest.validate();
            assertEquals(10, jdbc.queryForObject("SELECT count(*) FROM " + schema + ".flyway_schema_history WHERE success AND version IS NOT NULL", Integer.class));
            assertEquals("false", jdbc.queryForObject("SELECT column_default FROM information_schema.columns "
                    + "WHERE table_schema = ? AND table_name = 'customer_access_session_appointments' "
                    + "AND column_name = 'reminders_enabled'", String.class, schema));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM " + schema + ".fixed_appointment_series WHERE id = ? AND recurrence = 'MONTHLY' AND day_of_month = 2 AND weekday_ordinal IS NULL", Integer.class, legacySeriesId));
            assertEquals(legacySeriesId, jdbc.queryForObject("SELECT fixed_appointment_series_id FROM "
                    + schema + ".appointments WHERE id = ?", UUID.class, appointmentId));
            assertEquals(bookedAt.toLocalDate(), jdbc.queryForObject("SELECT fixed_original_occurrence_date FROM "
                    + schema + ".appointments WHERE id = ?", java.sql.Date.class, appointmentId).toLocalDate());
            assertTrue(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns "
                    + "WHERE table_schema = ? AND table_name = 'fixed_appointment_series' "
                    + "AND column_name = 'weekday_ordinal'", String.class, schema).equalsIgnoreCase("YES"));
            String recurrenceConstraint = jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint "
                    + "WHERE conname = 'ck_fixed_appointment_series_recurrence' AND conrelid = ?::regclass",
                    String.class, schema + ".fixed_appointment_series");
            assertTrue(recurrenceConstraint.contains("MONTHLY_WEEKDAY"));
            assertTrue(recurrenceConstraint.contains("weekday_ordinal"));
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }
}
