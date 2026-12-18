package com.barbersaas.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles("prod")
class FlywaySchemaIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private javax.sql.DataSource dataSource;

    private UUID barbershopId;
    private UUID barberId;
    private UUID customerId;
    private UUID serviceId;
    private UUID scheduleId;

    @AfterEach
    void cleanFixture() {
        if (barbershopId == null) {
            return;
        }
        jdbc.update("DELETE FROM push_subscriptions WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM availability_interests WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM appointment_services WHERE service_id = ?", serviceId);
        jdbc.update("DELETE FROM appointments WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM available_slots WHERE barber_id = ?", barberId);
        jdbc.update("DELETE FROM weekly_schedule WHERE barber_schedule_id = ?", scheduleId);
        jdbc.update("DELETE FROM schedule_blocks WHERE barber_schedule_id = ?", scheduleId);
        jdbc.update("DELETE FROM barber_schedules WHERE id = ?", scheduleId);
        jdbc.update("DELETE FROM services WHERE id = ?", serviceId);
        jdbc.update("DELETE FROM customers WHERE id = ?", customerId);
        jdbc.update("DELETE FROM barbers WHERE id = ?", barberId);
        jdbc.update("DELETE FROM barbershops WHERE id = ?", barbershopId);
        barbershopId = null;
    }

    @Test
    void flywayCreatesCurrentSchemaAndRecordsVersion() {
        assertEquals("1", jdbc.queryForObject(
                "SELECT version FROM flyway_schema_history WHERE success = true ORDER BY installed_rank LIMIT 1",
                String.class));
        assertEquals("10", jdbc.queryForObject(
                "SELECT version FROM flyway_schema_history WHERE success = true ORDER BY installed_rank DESC LIMIT 1",
                String.class));
        assertEquals(27, jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'",
                Integer.class));
        assertEquals("customer_access_sessions", jdbc.queryForObject(
                "SELECT to_regclass('public.customer_access_sessions')", String.class));
        assertEquals("customer_access_session_appointments", jdbc.queryForObject(
                "SELECT to_regclass('public.customer_access_session_appointments')", String.class));
        assertEquals("customer_access_recovery_tokens", jdbc.queryForObject(
                "SELECT to_regclass('public.customer_access_recovery_tokens')", String.class));
        assertEquals("customer_access_recovery_token_appointments", jdbc.queryForObject(
                "SELECT to_regclass('public.customer_access_recovery_token_appointments')", String.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'push_subscriptions' "
                        + "AND column_name = 'access_session_id'",
                Integer.class));
        assertEquals("fixed_appointment_series", jdbc.queryForObject(
                "SELECT to_regclass('public.fixed_appointment_series')", String.class));
        assertEquals("fixed_appointment_series_services", jdbc.queryForObject(
                "SELECT to_regclass('public.fixed_appointment_series_services')", String.class));
        assertEquals("fixed_appointment_occurrence_exceptions", jdbc.queryForObject(
                "SELECT to_regclass('public.fixed_appointment_occurrence_exceptions')", String.class));
    }

    @Test
    void upgradeFromV1KeepsExistingRowsAndRepeatedMigrationIsNoOp() {
        String schema = "schedule_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        try {
            var v1 = org.flywaydb.core.Flyway.configure().dataSource(dataSource)
                    .schemas(schema).defaultSchema(schema).target("1").load();
            v1.migrate();
            UUID shop = UUID.randomUUID();
            UUID barber = UUID.randomUUID();
            UUID customer = UUID.randomUUID();
            UUID service = UUID.randomUUID();
            UUID schedule = UUID.randomUUID();
            UUID monday = UUID.randomUUID();
            UUID wednesday = UUID.randomUUID();
            UUID appointmentWed = UUID.randomUUID();
            UUID appointmentMon = UUID.randomUUID();
            UUID block = UUID.randomUUID();
            UUID subscriptionId = UUID.randomUUID();
            jdbc.update("INSERT INTO " + schema + ".barbershops VALUES (?, 'Upgrade fixture', true)", shop);
            jdbc.update("INSERT INTO " + schema + ".barbers (id,name,email,phone,active,barbershop_id) VALUES (?, 'Fixture barber', ?, 'test', true, ?)", barber, barber + "@example.test", shop);
            jdbc.update("INSERT INTO " + schema + ".customers (id,name,phone,active,barbershop_id) VALUES (?, 'Fixture customer', 'test', true, ?)", customer, shop);
            jdbc.update("INSERT INTO " + schema + ".services (id,name,duration_minutes,price,active,barbershop_id) VALUES (?, 'Fixture service', 30, 40, true, ?)", service, shop);
            jdbc.update("INSERT INTO " + schema + ".barber_schedules (id,barber_id,max_booking_days,default_break_minutes) VALUES (?, ?, 30, 5)", schedule, barber);
            jdbc.update("INSERT INTO " + schema + ".weekly_schedule (id,barber_schedule_id,day_of_week,start_time,end_time,break_start_time,break_end_time,working_day) VALUES (?, ?, 'MONDAY','09:30','20:00','12:00','14:00',true)", monday, schedule);
            jdbc.update("INSERT INTO " + schema + ".weekly_schedule (id,barber_schedule_id,day_of_week,start_time,end_time,break_start_time,break_end_time,working_day) VALUES (?, ?, 'WEDNESDAY','09:30','12:00','10:30','11:00',true)", wednesday, schedule);
            jdbc.update("INSERT INTO " + schema + ".appointments (id,customer_id,barber_id,appointment_date_time,status,created_at,cancel_token) VALUES (?, ?, ?, '2026-10-14 10:00:00','SCHEDULED',now(),?)", appointmentWed, customer, barber, "migration-wed-" + appointmentWed);
            jdbc.update("INSERT INTO " + schema + ".appointments (id,customer_id,barber_id,appointment_date_time,status,created_at,cancel_token) VALUES (?, ?, ?, '2026-10-12 10:00:00','SCHEDULED',now(),?)", appointmentMon, customer, barber, "migration-mon-" + appointmentMon);
            jdbc.update("INSERT INTO " + schema + ".push_subscriptions "
                            + "(id,customer_id,endpoint,p256dh,auth,created_at,updated_at) "
                            + "VALUES (?, ?, ?, 'p256dh-fixture', 'auth-fixture', now(), now())",
                    subscriptionId, customer, "https://push.example.test/migration-" + subscriptionId);
            jdbc.update("INSERT INTO " + schema + ".schedule_blocks (id,barber_schedule_id,start_date_time,end_date_time,reason,created_at) VALUES (?, ?, '2026-10-14 12:00:00','2026-10-14 13:00:00','old block',now())", block, schedule);
            var v2 = org.flywaydb.core.Flyway.configure().dataSource(dataSource)
                    .schemas(schema).defaultSchema(schema).target("2").load();
            assertEquals(1, v2.migrate().migrationsExecuted);
            UUID extra = UUID.randomUUID();
            jdbc.update("INSERT INTO " + schema + ".schedule_extra_slots (id,barber_schedule_id,slot_date_time,created_at) VALUES (?, ?, '2026-10-12 19:00:00',now())", extra, schedule);
            var latest = org.flywaydb.core.Flyway.configure().dataSource(dataSource)
                    .schemas(schema).defaultSchema(schema).load();
            assertEquals(8, latest.migrate().migrationsExecuted);
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM " + schema + ".barbershops", Integer.class));
            assertEquals("MANUAL", jdbc.queryForObject("SELECT configuration_mode FROM " + schema + ".weekly_schedule WHERE id=?", String.class, wednesday));
            assertEquals(40, jdbc.queryForObject("SELECT default_duration_minutes FROM " + schema + ".weekly_schedule WHERE id=?", Integer.class, monday));
            assertEquals(List.of("09:30:00", "10:00:00", "11:00:00", "11:30:00", "12:00:00"),
                    jdbc.queryForList("SELECT slot_time::text FROM " + schema + ".weekly_schedule_slots WHERE weekly_schedule_id=? ORDER BY slot_time", String.class, wednesday));
            assertEquals(30, jdbc.queryForObject("SELECT reserved_duration_minutes FROM " + schema + ".appointments WHERE id=?", Integer.class, appointmentWed));
            assertEquals(40, jdbc.queryForObject("SELECT reserved_duration_minutes FROM " + schema + ".appointments WHERE id=?", Integer.class, appointmentMon));
            assertEquals("2026-10-14 10:00:00", jdbc.queryForObject("SELECT appointment_date_time::text FROM " + schema + ".appointments WHERE id=?", String.class, appointmentWed));
            assertEquals(40, jdbc.queryForObject("SELECT duration_minutes FROM " + schema + ".schedule_extra_slots WHERE id=?", Integer.class, extra));
            assertEquals("GENERAL", jdbc.queryForObject("SELECT origin FROM " + schema + ".schedule_blocks WHERE id=?", String.class, block));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM " + schema + ".appointment_reminder_deliveries", Integer.class));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM " + schema + ".push_subscriptions WHERE id=?", Integer.class, subscriptionId));
            assertNull(jdbc.queryForObject("SELECT access_session_id FROM " + schema + ".push_subscriptions WHERE id=?", UUID.class, subscriptionId));
            latest.validate();
            assertEquals(0, latest.migrate().migrationsExecuted);
            assertEquals(10, jdbc.queryForObject("SELECT count(*) FROM " + schema + ".flyway_schema_history WHERE success AND version IS NOT NULL", Integer.class));
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void criticalIndexesAndConstraintsExist() {
        assertEquals("ux_appointments_scheduled_slot", jdbc.queryForObject(
                "SELECT to_regclass('public.ux_appointments_scheduled_slot')", String.class));
        assertEquals("ux_push_subscriptions_endpoint", jdbc.queryForObject(
                "SELECT to_regclass('public.ux_push_subscriptions_endpoint')", String.class));
        assertEquals("ix_push_subscriptions_customer_id", jdbc.queryForObject(
                "SELECT to_regclass('public.ix_push_subscriptions_customer_id')", String.class));
        assertEquals(41, jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.table_constraints "
                        + "WHERE constraint_schema = 'public' AND constraint_type = 'FOREIGN KEY'",
                Integer.class));
        assertEquals("ix_appointments_reminder_due", jdbc.queryForObject(
                "SELECT to_regclass('public.ix_appointments_reminder_due')", String.class));
        assertEquals("appointment_reminder_deliveries", jdbc.queryForObject(
                "SELECT to_regclass('public.appointment_reminder_deliveries')", String.class));
        assertEquals("fixed_appointment_series_active_windows", jdbc.queryForObject(
                "SELECT to_regclass('public.fixed_appointment_series_active_windows')", String.class));
        assertEquals("fixed_appointment_series_rule_history", jdbc.queryForObject(
                "SELECT to_regclass('public.fixed_appointment_series_rule_history')", String.class));
        assertNotNull(jdbc.queryForObject(
                "SELECT constraint_name FROM information_schema.table_constraints "
                        + "WHERE constraint_schema = 'public' "
                        + "AND table_name = 'appointments' "
                        + "AND constraint_name = 'appointments_status_check'",
                String.class));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "FLYWAY_EMPTY_SCHEMA_TEST", matches = "true")
    void productionSchemaContainsNoDevelopmentSeedData() {
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM barbershops", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM barbers", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM admin_users", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM push_subscriptions", Integer.class));
    }

    @Test
    void scheduledSlotIndexBlocksDoubleBookingButAllowsCanceledReuse() {
        createFixture();
        LocalDateTime slot = LocalDateTime.now().plusDays(2);

        insertAppointment(UUID.randomUUID(), slot, "cancel-a", "SCHEDULED");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertAppointment(UUID.randomUUID(), slot, "cancel-b", "SCHEDULED"));
        insertAppointment(UUID.randomUUID(), slot, "cancel-c", "CANCELED");
    }

    @Test
    void criticalChecksAndUniquesRejectInvalidRows() {
        createFixture();
        LocalDateTime now = LocalDateTime.now().plusDays(3);

        assertThrows(DataIntegrityViolationException.class, () ->
                insertAppointment(UUID.randomUUID(), now, "status-check", "INVALID"));

        UUID appointmentId = UUID.randomUUID();
        insertAppointment(appointmentId, now, "duplicate-token", "SCHEDULED");
        assertThrows(DataIntegrityViolationException.class, () ->
                insertAppointment(UUID.randomUUID(), now.plusMinutes(30), "duplicate-token", "SCHEDULED"));

        jdbc.update("INSERT INTO weekly_schedule "
                        + "(id, barber_schedule_id, day_of_week, working_day) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), scheduleId, "MONDAY", true);
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO weekly_schedule "
                                + "(id, barber_schedule_id, day_of_week, working_day) VALUES (?, ?, ?, ?)",
                        UUID.randomUUID(), scheduleId, "MONDAY", true));

        UUID availableSlotId = UUID.randomUUID();
        jdbc.update("INSERT INTO available_slots "
                        + "(id, barber_id, available_date_time, status, created_at) VALUES (?, ?, ?, ?, ?)",
                availableSlotId, barberId, now, "AVAILABLE", LocalDateTime.now());
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO available_slots "
                                + "(id, barber_id, available_date_time, status, created_at) VALUES (?, ?, ?, ?, ?)",
                        UUID.randomUUID(), barberId, now, "AVAILABLE", LocalDateTime.now()));

        UUID endpointCustomerSubscription = UUID.randomUUID();
        jdbc.update("INSERT INTO push_subscriptions "
                        + "(id, customer_id, endpoint, p256dh, auth, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                endpointCustomerSubscription, customerId, "https://push.example.test/v1",
                "p256dh", "auth", LocalDateTime.now(), LocalDateTime.now());
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO push_subscriptions "
                                + "(id, customer_id, endpoint, p256dh, auth, created_at, updated_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                        UUID.randomUUID(), customerId, "https://push.example.test/v1",
                        "p256dh-2", "auth-2", LocalDateTime.now(), LocalDateTime.now()));
    }

    @Test
    void foreignKeysRejectUnknownReferences() {
        createFixture();
        assertThrows(DataIntegrityViolationException.class, () ->
                insertAppointment(UUID.randomUUID(), LocalDateTime.now().plusDays(4),
                        "unknown-customer", "SCHEDULED", UUID.randomUUID()));
    }

    private void createFixture() {
        barbershopId = UUID.randomUUID();
        barberId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        scheduleId = UUID.randomUUID();
        jdbc.update("INSERT INTO barbershops (id, name, active) VALUES (?, ?, ?)",
                barbershopId, "Schema Test", true);
        jdbc.update("INSERT INTO barbers "
                        + "(id, name, email, phone, active, barbershop_id) VALUES (?, ?, ?, ?, ?, ?)",
                barberId, "Barber Test", barberId + "@example.test", "11999999999", true, barbershopId);
        jdbc.update("INSERT INTO customers "
                        + "(id, name, phone, active, barbershop_id) VALUES (?, ?, ?, ?, ?)",
                customerId, "Customer Test", "11988888888", true, barbershopId);
        jdbc.update("INSERT INTO services "
                        + "(id, name, duration_minutes, price, active, barbershop_id) VALUES (?, ?, ?, ?, ?, ?)",
                serviceId, "Service Test", 30, 40.00, true, barbershopId);
        jdbc.update("INSERT INTO barber_schedules "
                        + "(id, barber_id, max_booking_days, default_break_minutes) VALUES (?, ?, ?, ?)",
                scheduleId, barberId, 30, 5);
    }

    private void insertAppointment(UUID id, LocalDateTime dateTime, String token, String status) {
        insertAppointment(id, dateTime, token, status, customerId);
    }

    private void insertAppointment(UUID id, LocalDateTime dateTime, String token,
                                   String status, UUID appointmentCustomerId) {
        jdbc.update("INSERT INTO appointments "
                        + "(id, customer_id, barber_id, appointment_date_time, status, created_at, cancel_token) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                id, appointmentCustomerId, barberId, dateTime, status, LocalDateTime.now(), token);
    }
}
